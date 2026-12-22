package world.empty.app

import android.content.Context
import org.json.JSONArray
import java.time.LocalDate
import java.time.ZoneId

data class ResourceSnapshot(
    val inputTokens: Long, val outputTokens: Long, val budgetTokens: Long,
    val dailyInputTokens: Long, val dailyOutputTokens: Long, val stepsToday: Int,
    val requestsLastMinute: Int, val tokensLastMinute: Long
) {
    val spentTokens get() = dailyInputTokens + dailyOutputTokens
    val remainingTokens get() = (budgetTokens - spentTokens).coerceAtLeast(0L)
    val chargePercent get() = if (budgetTokens <= 0L) 0 else
        ((remainingTokens * 100L) / budgetTokens).toInt().coerceIn(0, 100)
}

class ResourceMeter(context: Context, experimentId: String = "default") {
    private val prefs = context.getSharedPreferences("empty_world_resource_meter_$experimentId", Context.MODE_PRIVATE)
    private fun today() = LocalDate.now(ZoneId.systemDefault()).toString()

    fun snapshot(): ResourceSnapshot {
        if (prefs.getLong("budget_tokens", 0L) == 20_000L) prefs.edit().putLong("budget_tokens", DEFAULT_BUDGET).apply()
        rollDay()
        val now = System.currentTimeMillis()
        val times = requestTimes().filter { now - it < 60_000L }
        val recentTokens = tokenEvents().filter { now - it.first < 60_000L }.sumOf { it.second }
        return ResourceSnapshot(prefs.getLong("input_tokens", 0L), prefs.getLong("output_tokens", 0L),
            prefs.getLong("budget_tokens", DEFAULT_BUDGET), prefs.getLong("daily_input", 0L),
            prefs.getLong("daily_output", 0L), prefs.getInt("daily_steps", 0), times.size, recentTokens)
    }

    @Synchronized fun record(input: Long, output: Long) {
        rollDay()
        val a = input.coerceAtLeast(0L); val b = output.coerceAtLeast(0L)
        prefs.edit().putLong("input_tokens", prefs.getLong("input_tokens", 0L) + a)
            .putLong("output_tokens", prefs.getLong("output_tokens", 0L) + b)
            .putLong("daily_input", prefs.getLong("daily_input", 0L) + a)
            .putLong("daily_output", prefs.getLong("daily_output", 0L) + b).apply()
        val events = tokenEvents().filter { System.currentTimeMillis() - it.first < 60_000L } + (System.currentTimeMillis() to (a + b))
        val eventArray = JSONArray()
        events.forEach { (time, count) -> eventArray.put(org.json.JSONObject().put("time", time).put("tokens", count)) }
        prefs.edit().putString("token_events", eventArray.toString()).apply()
    }
    @Synchronized fun recordStep() {
        rollDay()
        prefs.edit().putInt("daily_steps", prefs.getInt("daily_steps", 0) + 1).apply()
    }
    @Synchronized fun markRequest() {
        val now = System.currentTimeMillis()
        val values = requestTimes().filter { now - it < 60_000L } + now
        val arr = JSONArray(); values.forEach { arr.put(it) }
        prefs.edit().putString("request_times", arr.toString()).apply()
    }
    fun millisUntilMinuteSlot(): Long {
        val times = requestTimes().filter { System.currentTimeMillis() - it < 60_000L }
        return if (times.size >= LOCAL_RPM_GUARD)
            (60_000L - (System.currentTimeMillis() - times.first())).coerceAtLeast(1000L) else 0L
    }
    fun setBudget(tokens: Long) { prefs.edit().putLong("budget_tokens", tokens.coerceAtLeast(1L)).apply() }

    private fun requestTimes(): List<Long> {
        val arr = try { JSONArray(prefs.getString("request_times", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { arr.optLong(it).takeIf { n -> n > 0L } }
    }
    private fun tokenEvents(): List<Pair<Long, Long>> {
        val arr = try { JSONArray(prefs.getString("token_events", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { i ->
            val item = arr.optJSONObject(i) ?: return@mapNotNull null
            val time = item.optLong("time", 0L)
            if (time <= 0L) null else time to item.optLong("tokens", 0L).coerceAtLeast(0L)
        }
    }
    private fun rollDay() {
        val day = today()
        if (prefs.getString("day_stamp", "") != day) {
            prefs.edit().putString("day_stamp", day).putLong("daily_input", 0L)
                .putLong("daily_output", 0L).putInt("daily_steps", 0).apply()
        }
    }
    companion object {
        const val DEFAULT_BUDGET = 200_000L
        const val LOCAL_RPM_GUARD = 8
    }
}
