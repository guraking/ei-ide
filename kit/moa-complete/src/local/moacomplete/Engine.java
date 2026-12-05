package local.moacomplete;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.util.concurrency.AppExecutorUtil;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 계산기 프로세스(bin/moa-complete.exe serve model) 하나를 띄우고 요청 · 답을 주고받는다. 앱 서비스(IDE 하나에 하나).
 * <ul>
 *   <li>처음 요청할 때 띄우고, {@link #IDLE_MINUTES} 분 동안 안 쓰면 끈다(모델 메모리를 돌려줌).</li>
 *   <li>프로세스가 죽으면 다음 요청 때 다시 띄운다. {@link #FAIL_WINDOW_MS} 안에 {@link #MAX_FAILS} 번 실패하면 이번 실행에서는 그만 쓰고 한 번 알린다.</li>
 *   <li>모든 요청은 답을 받거나 시간이 지나거나 끊기면 빈 글로 끝난다. 실패를 IDE 오류로 올리지 않는다(idea.log 에만 남김).</li>
 *   <li>모델 읽기(몇 초~)는 요청 스레드가 잠금을 쥔 채 기다리지 않는다. 띄우기만 잠금 안에서 하고, 준비 신호는 잠금 밖에서
 *       끊길 수 있게 기다린다. 읽기 시간 넘김은 따로 지켜본다({@link #watchLoad}).</li>
 * </ul>
 * 계산기는 네트워크를 쓰지 않고 표준 입출력으로만 말한다.
 */
public final class Engine implements Disposable {
    private static final Logger LOG = Logger.getInstance(Engine.class);
    static final String PLUGIN_ID = "local.moacomplete";
    private static final String EXE = "bin/moa-complete.exe";
    private static final String MODEL_DIR = "model";
    private static final String[] MODEL_FILES = {"model.gguf", "tokenizer.json"};
    static final String NOTIFICATION_GROUP = "Moa 코드 완성";
    /** 모델 읽기를 기다리는 최대 시간. 처음 켤 때 보안 프로그램이 1 GB 모델을 검사하면 오래 걸린다. */
    private static final long READY_TIMEOUT_SEC = 120;
    /** 이만큼 안 쓰면 계산기를 끈다. */
    static final long IDLE_MINUTES = 5;
    private static final long IDLE_CHECK_SEC = 60;
    private static final int MAX_FAILS = 3;
    private static final long FAIL_WINDOW_MS = TimeUnit.MINUTES.toMillis(10);
    /** stderr 마지막 줄을 알림에 넣을 때 최대 길이. */
    private static final int ERROR_TEXT_MAX = 300;
    /** 끝 번호를 읽으려고 프로세스가 끝나기를 기다리는 시간. */
    private static final long EXIT_WAIT_SEC = 1;

    enum State { NOT_STARTED, LOADING, READY, BUSY, UNAVAILABLE }

    private final Map<Long, CompletableFuture<String>> pending = new ConcurrentHashMap<>();
    private final AtomicLong nextId = new AtomicLong();
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final ScheduledFuture<?> idleCheck;
    /** process · stdin · ready 를 지킨다. 끊길 수 있게 기다려야 해서 synchronized 대신 쓴다. */
    private final ReentrantLock lock = new ReentrantLock();
    private Process process;
    private OutputStream stdin;
    private CountDownLatch ready;
    private volatile String startError;
    /** 파일 검사 결과(isEnabled 가 타자마다 부르므로 한 번만 본다). 빈 글이면 쓸 수 있음. */
    private volatile String missing;
    private volatile State state = State.NOT_STARTED;
    private volatile String unavailableReason;
    private volatile long lastUse;
    private volatile long lastMs = -1;
    private volatile String lastStderr = "";
    private int fails;
    private long firstFailAt;
    private volatile boolean notified;

    public Engine() {
        idleCheck = AppExecutorUtil.getAppScheduledExecutorService()
                .scheduleWithFixedDelay(this::stopIfIdle, IDLE_CHECK_SEC, IDLE_CHECK_SEC, TimeUnit.SECONDS);
    }

    static Engine get() {
        return ApplicationManager.getApplication().getService(Engine.class);
    }

    State state() {
        String reason = missingReason();
        return reason != null ? State.UNAVAILABLE : state;
    }

    /** 쓸 수 없는 이유(없으면 null): 윈도우가 아님 · 파일 없음 · 여러 번 실패. */
    String unavailableReason() {
        String reason = missingReason();
        return reason != null ? reason : state == State.UNAVAILABLE ? unavailableReason : null;
    }

    long lastMs() {
        return lastMs;
    }

    void addListener(Runnable r) {
        listeners.add(r);
    }

    void removeListener(Runnable r) {
        listeners.remove(r);
    }

    private void setState(State s) {
        state = s;
        for (Runnable r : listeners) {
            r.run();
        }
    }

    static Path base() {
        IdeaPluginDescriptor plugin = PluginManagerCore.getPlugin(PluginId.getId(PLUGIN_ID));
        if (plugin == null) {
            return null;
        }
        Path path = plugin.getPluginPath();
        // 설정 폴더 plugins 에 jar 하나만 넣은 시험판이면 플러그인 경로가 jar 파일이다. 그 옆 폴더를 본다.
        return Files.isDirectory(path) ? path : path.getParent();
    }

    private String missingReason() {
        String m = missing;
        if (m == null) {
            m = checkFiles();
            missing = m == null ? "" : m;
        }
        return m == null || m.isEmpty() ? null : m;
    }

    private static String checkFiles() {
        if (!SystemInfo.isWindows) {
            return Texts.get("engine.notWindows");
        }
        Path base = base();
        if (base == null || !Files.isRegularFile(base.resolve(EXE))) {
            return Texts.get("engine.noExe", base == null ? "?" : base.resolve(EXE).toString());
        }
        for (String name : MODEL_FILES) {
            Path file = base.resolve(MODEL_DIR).resolve(name);
            if (!Files.isRegularFile(file)) {
                return Texts.get("engine.noModel", file.toString());
            }
        }
        return null;
    }

    /**
     * prompt 의 커서 자리에 들어갈 글. 실패 · 시간 넘김 · 쓸 수 없음이면 빈 글.
     * 기다리는 동안 끊기면(타자를 더 침) 계산기에 그만두라고 보내고 InterruptedException 을 그대로 던진다.
     */
    String complete(String prompt, int maxTokens, int maxLines, long timeoutMs) throws InterruptedException {
        if (state() == State.UNAVAILABLE) {
            return "";
        }
        lastUse = System.currentTimeMillis();
        long started = System.currentTimeMillis();
        CountDownLatch loaded;
        lock.lockInterruptibly();
        try {
            loaded = ensureStarted();
        } catch (IOException e) {
            failed(e.getMessage());
            return "";
        } finally {
            lock.unlock();
        }
        // 모델을 읽는 중이면 이 요청의 시간 안에서만 기다린다. 읽기 실패 · 시간 넘김은 watchLoad · processEnded 가 다룬다.
        if (!loaded.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            return "";
        }
        long id = nextId.incrementAndGet();
        CompletableFuture<String> answer = new CompletableFuture<>();
        lock.lockInterruptibly();
        try {
            if (process == null || !process.isAlive() || startError != null) {
                return "";
            }
            pending.put(id, answer);
            JsonObject req = new JsonObject();
            req.addProperty("id", id);
            req.addProperty("prompt", prompt);
            req.addProperty("max_tokens", maxTokens);
            req.addProperty("max_lines", maxLines);
            send(req);
        } catch (IOException e) {
            pending.remove(id);
            LOG.info("Moa 코드 완성: 요청을 보내지 못했습니다: " + e.getMessage());
            return "";
        } finally {
            lock.unlock();
        }
        setState(State.BUSY);
        long remaining = Math.max(0, timeoutMs - (System.currentTimeMillis() - started));
        try {
            String text = answer.get(remaining, TimeUnit.MILLISECONDS);
            lastMs = System.currentTimeMillis() - started;
            return text;
        } catch (InterruptedException e) {
            cancel(id);
            throw e;
        } catch (TimeoutException e) {
            LOG.info("Moa 코드 완성: " + timeoutMs + " ms 안에 답이 없어 그만둡니다");
            cancel(id);
            return "";
        } catch (ExecutionException e) {
            return "";
        } finally {
            pending.remove(id);
            if (pending.isEmpty() && state == State.BUSY) {
                setState(State.READY);
            }
        }
    }

    private void cancel(long id) {
        JsonObject req = new JsonObject();
        req.addProperty("id", id);
        req.addProperty("cancel", true);
        // 끊긴 스레드에서도 보내야 하므로 lockInterruptibly 가 아닌 lock 을 쓴다. 잠금 안의 일은 짧다(쓰기 한 줄).
        lock.lock();
        try {
            if (process == null || !process.isAlive()) {
                return;
            }
            send(req);
        } catch (IOException e) {
            LOG.info("Moa 코드 완성: 그만두기를 보내지 못했습니다: " + e.getMessage());
        } finally {
            lock.unlock();
        }
    }

    private void send(JsonObject req) throws IOException {
        stdin.write((req + "\n").getBytes(StandardCharsets.UTF_8));
        stdin.flush();
    }

    /** 이미 떠 있으면 그 준비 신호를, 아니면 띄우고 새 준비 신호를 돌려준다. lock 안에서 부른다. 모델 읽기는 기다리지 않는다. */
    private CountDownLatch ensureStarted() throws IOException {
        if (process != null && process.isAlive()) {
            return ready;
        }
        Path base = base();
        if (base == null) {
            throw new IOException(Texts.get("engine.noExe", "?"));
        }
        ProcessBuilder pb = new ProcessBuilder(base.resolve(EXE).toString(), "serve", base.resolve(MODEL_DIR).toString());
        // 계산 스레드는 논리 코어의 반(2~8). 나머지는 IDE 가 쓴다.
        int threads = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors() / 2));
        pb.environment().put("CANDLE_NUM_THREADS", Integer.toString(threads));
        pb.environment().put("RAYON_NUM_THREADS", Integer.toString(threads));
        setState(State.LOADING);
        startError = null;
        lastStderr = "";
        CountDownLatch latch = new CountDownLatch(1);
        Process p = pb.start();
        process = p;
        stdin = p.getOutputStream();
        ready = latch;
        Thread out = new Thread(() -> readAnswers(p, latch), "Moa 코드 완성 답 읽기");
        out.setDaemon(true);
        out.start();
        Thread err = new Thread(() -> readErrors(p), "Moa 코드 완성 오류 읽기");
        err.setDaemon(true);
        err.start();
        AppExecutorUtil.getAppExecutorService().execute(() -> watchLoad(p, latch, threads));
        return latch;
    }

    /** 모델 읽기를 READY_TIMEOUT_SEC 까지 지켜본다. 넘기면 끄고 실패로 센다. 읽기 실패(프로세스 끝남)는 processEnded 가 센다. */
    private void watchLoad(Process p, CountDownLatch latch, int threads) {
        try {
            if (!latch.await(READY_TIMEOUT_SEC, TimeUnit.SECONDS)) {
                startError = Texts.get("engine.loadTimeout", READY_TIMEOUT_SEC);
                // 끝나면 readAnswers 가 processEnded 로 startError 를 실패로 센다.
                p.destroyForcibly();
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        if (startError == null && p.isAlive()) {
            LOG.info("Moa 코드 완성: 계산기 준비됨 (스레드 " + threads + ")");
            if (state == State.LOADING) {
                setState(State.READY);
            }
        }
    }

    private void readAnswers(Process p, CountDownLatch latch) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                handleLine(line, latch);
            }
        } catch (IOException e) {
            LOG.info("Moa 코드 완성: 답 읽기 끝남: " + e.getMessage());
        } finally {
            processEnded(p, latch);
        }
    }

    private void handleLine(String line, CountDownLatch latch) {
        JsonObject v;
        try {
            v = JsonParser.parseString(line).getAsJsonObject();
        } catch (RuntimeException e) {
            LOG.info("Moa 코드 완성: 알 수 없는 줄: " + line);
            return;
        }
        if (v.has("ready")) {
            latch.countDown();
            return;
        }
        if (!v.has("id")) {
            if (v.has("error")) {
                startError = v.get("error").getAsString();
                latch.countDown();
            }
            return;
        }
        CompletableFuture<String> answer = pending.get(v.get("id").getAsLong());
        if (v.has("error")) {
            LOG.info("Moa 코드 완성 계산 실패: " + v.get("error").getAsString());
        }
        if (answer != null) {
            answer.complete(v.has("text") ? v.get("text").getAsString() : "");
        }
    }

    private void readErrors(Process p) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.isBlank()) {
                    lastStderr = line.length() > ERROR_TEXT_MAX ? line.substring(0, ERROR_TEXT_MAX) : line;
                    LOG.info("Moa 코드 완성 계산기: " + line);
                }
            }
        } catch (IOException ignored) {
            // 프로세스가 끝나 파이프가 닫힘
        }
    }

    /**
     * 프로세스가 끝났다. stop() 이 끈 것이면(이미 process 가 바뀜) 할 일이 없다.
     * 그 밖(읽기 실패 · 읽기 시간 넘김 · 계산 중 죽음)은 실패로 세고, 기다리던 요청은 빈 글로 끝낸다.
     */
    private void processEnded(Process p, CountDownLatch latch) {
        lock.lock();
        try {
            if (process != p) {
                latch.countDown();
                return;
            }
            process = null;
            stdin = null;
        } finally {
            lock.unlock();
        }
        String why = startError;
        if (why == null) {
            // 준비 신호 전에 끝났으면 켜지자마자 끝난 것(보안 프로그램이 막는 경우가 많다).
            why = latch.getCount() > 0 ? Texts.get("engine.exited") + " " + lastStderr
                    : Texts.get("engine.died", exitCode(p), lastStderr);
            // complete() 가 준비 신호 뒤에 startError 로 「이미 끝남」을 알아챈다.
            startError = why;
        }
        latch.countDown();
        for (CompletableFuture<String> answer : pending.values()) {
            answer.complete("");
        }
        failed(why);
    }

    /** 끝 번호. 출력이 닫힌 직후에는 아직 안 끝났을 수 있어 잠깐 기다린다. */
    private static String exitCode(Process p) {
        try {
            return p.waitFor(EXIT_WAIT_SEC, TimeUnit.SECONDS) ? Integer.toString(p.exitValue()) : "?";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "?";
        }
    }

    private void failed(String why) {
        LOG.warn("Moa 코드 완성 계산기를 쓰지 못했습니다: " + why);
        long now = System.currentTimeMillis();
        boolean giveUp;
        lock.lock();
        try {
            if (now - firstFailAt > FAIL_WINDOW_MS) {
                firstFailAt = now;
                fails = 0;
            }
            fails++;
            giveUp = fails >= MAX_FAILS;
            if (giveUp) {
                unavailableReason = why;
            }
        } finally {
            lock.unlock();
        }
        setState(giveUp ? State.UNAVAILABLE : State.NOT_STARTED);
        if (giveUp && !notified) {
            notified = true;
            NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP)
                    .createNotification(Texts.get("engine.gaveUp.title"), Texts.get("engine.gaveUp.text", why), NotificationType.WARNING)
                    .notify(null);
        }
    }

    /** 설정에서 다시 켤 때 실패 기록을 지운다. */
    void resetFailures() {
        lock.lock();
        try {
            fails = 0;
            notified = false;
            missing = null;
        } finally {
            lock.unlock();
        }
        if (state == State.UNAVAILABLE) {
            setState(State.NOT_STARTED);
        }
    }

    private void stopIfIdle() {
        if (pending.isEmpty() && System.currentTimeMillis() - lastUse > TimeUnit.MINUTES.toMillis(IDLE_MINUTES)) {
            stop();
        }
    }

    /** 계산기를 끈다(바로 끝낸다). */
    void stop() {
        Process p;
        OutputStream in;
        lock.lock();
        try {
            p = process;
            in = stdin;
            if (p == null) {
                return;
            }
            process = null;
            stdin = null;
        } finally {
            lock.unlock();
        }
        try {
            in.close();
        } catch (IOException ignored) {
            // 이미 닫힘
        }
        // 계산기는 남길 것이 없어 바로 끝내도 된다. 기다리지 않아 IDE 끄기를 늦추지 않는다.
        p.destroyForcibly();
        if (state != State.UNAVAILABLE) {
            setState(State.NOT_STARTED);
        }
        LOG.info("Moa 코드 완성: 계산기를 껐습니다");
    }

    @Override
    public void dispose() {
        idleCheck.cancel(false);
        stop();
    }
}
