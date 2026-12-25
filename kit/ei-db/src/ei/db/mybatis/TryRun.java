package ei.db.mybatis;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.process.CapturingProcessHandler;
import com.intellij.execution.process.ProcessOutput;

import java.util.function.BooleanSupplier;

/** 컴파일러 · 빌드 도구를 돌리고 글을 받는다. 멈추면 그 도구가 띄운 것까지 끈다. */
final class TryRun {
  private static final int POLL_MILLIS = 200;

  private TryRun() {}

  static ProcessOutput run(GeneralCommandLine line, int timeoutMillis, BooleanSupplier stop) throws ExecutionException {
    CapturingProcessHandler process = new CapturingProcessHandler(line);
    Thread watcher = Thread.ofVirtual().start(() -> {
      try {
        while (!stop.getAsBoolean()) Thread.sleep(POLL_MILLIS);
        process.destroyProcess();
      }
      catch (InterruptedException e) {
        // 도구가 먼저 끝났다.
      }
    });
    try {
      return process.runProcess(timeoutMillis, true);
    }
    finally {
      watcher.interrupt();
    }
  }
}
