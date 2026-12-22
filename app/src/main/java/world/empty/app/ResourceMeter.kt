package world.empty.app

import android.content.Context

data class ResourceSnapshot(
    val inputTokens: Long,
    val outputTokens: Long,
    val budgetTokens: Long
) {
    val spentTokens: Long get() = inputTokens + outputTokens
    val remainingTokens: Long get() = (budgetTokens - spentTokens).coerceAtLeast(0L)
    val chargePercent: Int get() =
        if (budgetTokens <= 0L) 0 else ((remainingTokens * 100L) / budgetTokens).toInt().coerceIn(0, 100)
}

class ResourceMeter(context: Context) {
    private val prefs = context.getSharedPreferences("empty_world_resource_meter", Context.MODE_PRIVATE)

    fun snapshot(): ResourceSnapshot = ResourceSnapshot(
        inputTokens = prefs.getLong("input_tokens", 0L),
        outputTokens = prefs.getLong("output_tokens", 0L),
        budgetTokens = prefs.getLong("budget_tokens", DEFAULT_BUDGET)
    )

    fun record(input: Long, output: Long) {
        prefs.edit()
            .putLong("input_tokens", snapshot().inputTokens + input.coerceAtLeast(0L))
            .putLong("output_tokens", snapshot().outputTokens + output.coerceAtLeast(0L))
            .apply()
    }

    fun setBudget(tokens: Long) {
        prefs.edit().putLong("budget_tokens", tokens.coerceAtLeast(1L)).apply()
    }

    companion object {
        const val DEFAULT_BUDGET = 20_000L
    }
}
