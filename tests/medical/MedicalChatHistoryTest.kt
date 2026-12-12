import com.geniex.demo.medical.MedicalChatHistory
fun main() {
    val history = MedicalChatHistory()
    check(!history.hasMessages)
    val body = "Cefepime: 40 mg/mL; particles ≥10 μm\n**Citation:** [7346233]"
    repeat(50) { i ->
        history.question("Question $i", "2026-12-12T00:00:00Z", "Qwen", "hybrid", 8192)
        history.response(body + " $i", "2026-12-12T00:00:01Z", 1234)
    }
    val exported = history.render("now")
    check(exported.contains("Questions: 50"))
    check(exported.contains("Test 1 | Question"))
    check(exported.contains("Test 50 | Response"))
    check(exported.contains(body + " 0"))
    check(exported.contains(body + " 49"))
    check(exported.contains("Configured context: 8192"))
    check(exported.contains("End-to-end response time: 1234 ms"))
    check(String(exported.toByteArray(Charsets.UTF_8), Charsets.UTF_8) == exported)
    check(history.hasMessages) // Rendering / picker cancellation must not clear.
    history.clear()
    check(!history.hasMessages)
    history.question("new test", "now", "none", "none", null)
    check(history.render("now").contains("Test 1 | Question"))
    check(!history.render("now").contains(body))
    println("MedicalChatHistory tests passed")
}
