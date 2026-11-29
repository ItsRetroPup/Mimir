package pup.app.mimir.data

import android.content.Context
import pup.app.mimir.domain.ToolUsage
import pup.app.mimir.domain.UsageStats

/** Keeps [UsageStats] in its own preferences file, so it survives restarts and app updates. */
class UsageStatsStore(context: Context) {
    private val prefs = context.getSharedPreferences("mimir_stats", Context.MODE_PRIVATE)

    @Synchronized
    fun load(): UsageStats {
        val since = prefs.getLong(KEY_SINCE, 0L).takeIf { it > 0L } ?: System.currentTimeMillis().also {
            prefs.edit().putLong(KEY_SINCE, it).apply()
        }
        val tools = prefs.all.keys
            .filter { it.startsWith(GAMES_PREFIX) }
            .associate { key ->
                val tool = key.removePrefix(GAMES_PREFIX)
                tool to ToolUsage(
                    games = prefs.getInt(key, 0),
                    spaceSavedBytes = prefs.getLong(SAVED_PREFIX + tool, 0L),
                )
            }
        return UsageStats(sinceMillis = since, tools = tools)
    }

    /**
     * Adds results to the stored totals and returns the new totals. It is called after every
     * finished game, so it writes with commit(): that waits until the totals are on disk, whereas
     * apply() writes later and can lose the last game if the app is killed straight after.
     */
    @Synchronized
    fun record(key: String, games: Int, spaceSavedBytes: Long): UsageStats {
        val updated = load().record(key, games, spaceSavedBytes)
        val usage = updated.usage(key)
        prefs.edit()
            .putInt(GAMES_PREFIX + key, usage.games)
            .putLong(SAVED_PREFIX + key, usage.spaceSavedBytes)
            .commit()
        return updated
    }

    /** Deletes every tool's totals and starts counting again from now. This can't be undone. */
    @Synchronized
    fun reset(): UsageStats {
        val now = System.currentTimeMillis()
        prefs.edit().clear().putLong(KEY_SINCE, now).apply()
        return UsageStats(sinceMillis = now)
    }

    private companion object {
        const val KEY_SINCE = "since"
        const val GAMES_PREFIX = "games_"
        const val SAVED_PREFIX = "saved_"
    }
}
