import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 0단계 점검: 회사 PC 에서 AI 엔진이 막히는지 본다. 모델 없이 돈다.
 * 1) exe 방식: engine\cpu\llama-server.exe 를 띄워 판 번호를 받는다.
 * 2) exe + CUDA: engine\cuda\llama-server.exe 가 그래픽 카드를 찾는다.
 * 3) DLL 방식: Moa 의 jbr(java.exe) 안으로 CUDA DLL 을 읽어 그래픽 카드를 찾는다(exe 를 따로 띄우지 않음).
 * 실행: check.bat (Moa 의 jbr 로 check\EngineCheck.class 를 돈다, javac --release 22 로 만든 것). 결과는 화면과 check-result.txt 에.
 */
public class EngineCheck {
  private static final int EXE_WAIT_SECONDS = 60;
  private static final List<String> REPORT = new ArrayList<>();
  private static final List<String> ORDER = List.of(
    "vcruntime140.dll", "vcruntime140_1.dll", "msvcp140.dll", "cudart64_12.dll", "cublasLt64_12.dll", "cublas64_12.dll",
    "libunwind.dll", "libc++.dll", "libomp.dll", "ggml-base.dll", "ggml-cuda.dll");
  private static final int DESCRIPTION = 256;

  public static void main(String[] args) throws Throwable {
    Path home = Path.of(args.length > 0 ? args[0] : ".").toAbsolutePath().normalize();
    say("도우미 폴더: " + home);
    say("Java: " + System.getProperty("java.version") + " (" + System.getProperty("java.home") + ")");
    say("");
    say("== 1) exe 방식, CPU ==");
    exe(home.resolve("engine/cpu/llama-server.exe"), "--version");
    say("");
    say("== 2) exe 방식, 그래픽 카드(CUDA) ==");
    exe(home.resolve("engine/cuda/llama-server.exe"), "--list-devices");
    say("");
    say("== 3) DLL 방식(Moa 의 java 안으로 읽기) ==");
    try {
      dll(home.resolve("engine/cuda"));
    }
    catch (Throwable t) {
      say("[실패] " + t);
    }
    Path out = home.resolve("check-result.txt");
    Files.write(out, REPORT, StandardCharsets.UTF_8);
    System.out.println();
    System.out.println("결과를 " + out + " 에 적었습니다. 이 글을 Claude 에 그대로 붙여 주세요.");
  }

  private static void say(String line) {
    System.out.println(line);
    REPORT.add(line);
  }

  private static void exe(Path exe, String arg) {
    if (!Files.isRegularFile(exe)) {
      say("[실패] 없음: " + exe);
      return;
    }
    try {
      // 출력은 파일로 받는다. 파이프를 읽으며 기다리면 exe 가 멈췄을 때(오류 창이 떠 있는 등) 시간 제한이 듣지 않는다.
      Path out = Files.createTempFile("moa-ai-check", ".txt");
      Process p = new ProcessBuilder(exe.toString(), arg).directory(exe.getParent().toFile()).redirectErrorStream(true)
        .redirectOutput(out.toFile()).start();
      boolean done = p.waitFor(EXE_WAIT_SECONDS, TimeUnit.SECONDS);
      if (!done) p.destroyForcibly().waitFor(EXE_WAIT_SECONDS, TimeUnit.SECONDS);
      List<String> lines = new String(Files.readAllBytes(out), StandardCharsets.UTF_8).lines().toList();
      Files.deleteIfExists(out);
      if (!done) {
        for (String l : lines) say("   " + l);
        say("[실패] " + EXE_WAIT_SECONDS + "초 안에 끝나지 않았습니다(오류 창이 떴거나 보안 프로그램이 검사 중일 수 있음).");
        return;
      }
      for (String l : lines) say("   " + l);
      int code = p.exitValue();
      if (code == 0xC0000135) say("[실패] DLL 을 찾지 못해 시작하지 못했습니다(보안 프로그램이 DLL 을 막았거나 그래픽 드라이버 없음).");
      else if (code != 0) say("[실패] 종료 번호 " + code + " (0x" + Integer.toHexString(code) + ")");
      else if (arg.equals("--list-devices") && lines.stream().noneMatch(l -> l.contains("CUDA"))) say("[실패] 실행은 됐지만 CUDA 그래픽 카드가 안 보입니다.");
      else say("[통과]");
    }
    catch (IOException e) {
      say("[실패] 실행이 막혔습니다(보안 프로그램일 수 있음): " + e.getMessage());
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void dll(Path dir) throws Throwable {
    for (String name : ORDER) {
      Path dll = dir.resolve(name);
      if (!Files.isRegularFile(dll)) {
        say("[실패] 없음: " + dll);
        return;
      }
      try {
        System.load(dll.toString());
        say("   읽음: " + name);
      }
      catch (UnsatisfiedLinkError e) {
        say("[실패] 못 읽음: " + name + " — " + e.getMessage());
        say("   보안 프로그램이 DLL 을 막았거나 그래픽 드라이버가 없을 수 있습니다.");
        return;
      }
    }
    try (Arena arena = Arena.ofConfined()) {
      SymbolLookup cuda = SymbolLookup.libraryLookup(dir.resolve("ggml-cuda.dll"), arena);
      Linker linker = Linker.nativeLinker();
      MethodHandle count = linker.downcallHandle(cuda.find("ggml_backend_cuda_get_device_count").orElseThrow(),
                                                 FunctionDescriptor.of(ValueLayout.JAVA_INT));
      MethodHandle describe = linker.downcallHandle(cuda.find("ggml_backend_cuda_get_device_description").orElseThrow(),
                                                    FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
      MethodHandle memory = linker.downcallHandle(cuda.find("ggml_backend_cuda_get_device_memory").orElseThrow(),
                                                  FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
      int n = (int)count.invokeExact();
      if (n <= 0) {
        say("[실패] DLL 은 읽었지만 CUDA 그래픽 카드를 찾지 못했습니다(드라이버가 오래됐을 수 있음).");
        return;
      }
      for (int k = 0; k < n; k++) {
        MemorySegment desc = arena.allocate(DESCRIPTION);
        describe.invokeExact(k, desc, (long)DESCRIPTION);
        MemorySegment free = arena.allocate(ValueLayout.JAVA_LONG);
        MemorySegment total = arena.allocate(ValueLayout.JAVA_LONG);
        memory.invokeExact(k, free, total);
        say(String.format("[통과] 그래픽 카드 %d: %s, 메모리 %.1f GB 중 %.1f GB 비어 있음", k, desc.getString(0),
                          total.get(ValueLayout.JAVA_LONG, 0) / 1073741824.0, free.get(ValueLayout.JAVA_LONG, 0) / 1073741824.0));
      }
    }
  }
}
