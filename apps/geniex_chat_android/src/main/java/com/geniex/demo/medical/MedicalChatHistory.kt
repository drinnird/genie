package com.geniex.demo.medical

/** Session transcript independent of the bounded RecyclerView and model context.
 * Access on the UI thread only. No disk writes until the user chooses a file.
 */
class MedicalChatHistory {
    private val entries = mutableListOf<String>()
    private var questionCount = 0
    val hasMessages: Boolean get() = entries.isNotEmpty()

    fun question(text: String, utc: String, model: String, requestedCompute: String, context: Int?) {
        questionCount++
        entries.add("Test $questionCount | Question | $utc\nModel: $model\nRequested compute: $requestedCompute\nConfigured context: ${context?.toString() ?: "N/A"}\n\n$text")
    }

    fun response(text: String, utc: String, elapsedMs: Long) {
        entries.add("Test $questionCount | Response | $utc\nEnd-to-end response time: ${elapsedMs.coerceAtLeast(0)} ms\n\n$text")
    }

    fun render(savedUtc: String): String = buildString {
        append("GenieX Medical - test chat history\nExported (UTC): $savedUtc\nQuestions: $questionCount\n")
        append("Requested compute and configured context are not measured backend utilization. Response time includes retrieval and any AI work.\n\n")
        append(entries.joinToString("\n\n--------------------\n\n"))
        append('\n')
    }

    fun clear() { entries.clear(); questionCount = 0 }
}
