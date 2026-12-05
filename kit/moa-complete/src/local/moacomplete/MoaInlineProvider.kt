package local.moacomplete

import com.intellij.codeInsight.inline.completion.InlineCompletionEvent
import com.intellij.codeInsight.inline.completion.InlineCompletionProvider
import com.intellij.codeInsight.inline.completion.InlineCompletionProviderID
import com.intellij.codeInsight.inline.completion.InlineCompletionRequest
import com.intellij.codeInsight.inline.completion.elements.InlineCompletionGrayTextElement
import com.intellij.codeInsight.inline.completion.suggestion.InlineCompletionSingleSuggestion
import com.intellij.codeInsight.inline.completion.suggestion.InlineCompletionSuggestion
import com.intellij.openapi.application.readAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible

/**
 * IntelliJ 인라인 완성(회색 글자)에 Moa 계산기를 붙인다. Tab · Ctrl+→ · Esc · Shift+Alt+\ 는 IntelliJ 기본 동작 그대로다.
 * 이 파일만 Kotlin 이다: 이 인터페이스의 id 는 Kotlin 값 클래스라 자바로는 구현할 수 없다. 나머지 일은 자바(MoaComplete)가 한다.
 * 새 타자가 오면 IntelliJ 가 이 코루틴을 끊는다. 기다리기(delay)와 계산기 대기(runInterruptible)는 끊기면 바로 멈춘다.
 */
class MoaInlineProvider : InlineCompletionProvider {
  override val id: InlineCompletionProviderID = InlineCompletionProviderID("MoaComplete")

  override fun isEnabled(event: InlineCompletionEvent): Boolean =
    MoaComplete.accepts(event is InlineCompletionEvent.DocumentChange, event is InlineCompletionEvent.DirectCall)

  override suspend fun getSuggestion(request: InlineCompletionRequest): InlineCompletionSuggestion {
    if (request.event is InlineCompletionEvent.DocumentChange) {
      delay(MoaComplete.delayMs().toLong())
    }
    val input = readAction { MoaComplete.prepare(request.file, request.document, request.endOffset) }
    val text = if (input == null) "" else runInterruptible(Dispatchers.IO) { MoaComplete.complete(input) }
    return InlineCompletionSingleSuggestion.build {
      if (text.isNotEmpty()) {
        emit(InlineCompletionGrayTextElement(text))
      }
    }
  }
}
