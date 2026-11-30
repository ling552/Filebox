package com.lingling.filebox

import android.graphics.Color
import android.text.Editable
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import java.util.Locale

object SyntaxHighlighter {
    private val keywordColor = Color.rgb(153, 67, 125)
    private val stringColor = Color.rgb(49, 126, 89)
    private val numberColor = Color.rgb(195, 117, 44)
    private val commentColor = Color.rgb(133, 129, 142)
    private val keyColor = Color.rgb(72, 112, 176)

    fun apply(editable: Editable, filename: String) {
        editable.getSpans(0, editable.length, ForegroundColorSpan::class.java).forEach { editable.removeSpan(it) }
        val text = editable.toString()
        val ext = filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        fun mark(regex: Regex, color: Int) {
            regex.findAll(text).forEach { match -> editable.setSpan(ForegroundColorSpan(color), match.range.first, match.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        }
        when (ext) {
            "json" -> {
                mark(Regex("\"(?:\\\\.|[^\"\\\\])*\"(?=\\s*:)", RegexOption.MULTILINE), keyColor)
                mark(Regex(":\\s*(\"(?:\\\\.|[^\"\\\\])*\")"), stringColor)
                mark(Regex("\\b(?:true|false|null)\\b"), keywordColor)
                mark(Regex("\\b-?\\d+(?:\\.\\d+)?\\b"), numberColor)
            }
            "kt", "kts", "java", "js", "ts", "py", "html", "xml", "css", "sh" -> {
                mark(Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), stringColor)
                mark(Regex("//[^\\n]*|/\\*[\\s\\S]*?\\*/|#[^\\n]*"), commentColor)
                mark(Regex("\\b(class|fun|val|var|if|else|when|for|while|return|object|interface|import|package|public|private|protected|static|void|int|boolean|const|let|function|def|from|as|new|this|try|catch|throw|async|await)\\b"), keywordColor)
                mark(Regex("\\b\\d+(?:\\.\\d+)?\\b"), numberColor)
            }
        }
    }
}
