import com.geniex.demo.PerformanceTuning as P
fun main() {
    val high = 6L * 1024 * 1024 * 1024
    val low = 3L * 1024 * 1024 * 1024
    for (backend in listOf("npu", "cpu", "gpu", "hybrid")) {
        check(P.llamaConfig(high, backend).nCtx == 8192)
        check(P.llamaConfig(high, backend, 0).nCtx == 2048)
        check(P.llamaConfig(low, backend).nCtx == 8192)
        check(P.llamaConfig(low, backend, 0).nCtx == 1024)
        for (ctx in listOf(1024, 2048, 4096, 8192)) {
            check(P.llamaConfig(high, backend, ctx).nCtx == ctx)
            val fixed = P.llamaConfig(low, backend, ctx)
            check(fixed.nCtx == ctx)
            check(fixed.nBatch == 128 && fixed.nUBatch == 64)
        }
        check(P.llamaConfig(high, backend, -1).nCtx == 2048)
        check(P.llamaConfig(high, backend, 16384).nCtx == 2048)
        check(P.llamaConfig(0, backend).nCtx == 8192)
    }
    check(P.llamaConfig(4L * 1024 * 1024 * 1024 - 1, "hybrid", 0).nCtx == 1024)
    check(P.llamaConfig(4L * 1024 * 1024 * 1024, "hybrid", 0).nCtx == 2048)
    check(P.responseBudget("a".repeat(2500), 1024, 512) == 0)
    check(P.responseBudget("a".repeat(2500), 4096, 512) == 512)
    check(P.responseBudget("a".repeat(8000), 4096, 512) == 0)
    check(P.responseBudget("a".repeat(8000), 8192, 512) == 512)
    check(P.QAIRT_CONTEXT_BUDGET_TOKENS == 2048)
    println("PASS: all context selection, Auto-only low-memory fallback and fixed context preservation, invalid input, and response-budget assertions")
}
