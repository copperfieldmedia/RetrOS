package org.retros.console.emulation.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.retros.console.online.AchievementMedia

internal sealed class AchievementNotice {
    abstract val id: Int
    abstract val title: String
    data class Connected(override val id: Int, override val title: String, val earned: Int, val total: Int) : AchievementNotice()
    data class Unlock(override val id: Int, override val title: String, val description: String, val badge: String,
        val points: Int, val imageUrl:String?=null) : AchievementNotice()

    companion object {
        fun from(event: Array<String>): AchievementNotice? {
            val id = event.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            return when (event.firstOrNull()) {
                "connected" -> if (event.size == 5) {
                    val total = event[4].toIntOrNull()?.takeIf { it > 0 } ?: return null
                    Connected(id, event[2], event[3].toIntOrNull()?.coerceIn(0,total) ?: return null, total)
                } else null
                "award" -> if (event.size in 6..7) Unlock(id, event[2], event[3], AchievementMedia.badgeId(event[4]),
                    event[5].toIntOrNull()?.coerceAtLeast(0) ?: return null,AchievementMedia.unlockedBadgeUrl(event.getOrNull(6).orEmpty())) else null
                else -> null
            }
        }
    }
}

/** Owned by the running game, so rotating or moving the activity cannot lose pending unlocks. */
internal class AchievementNotices {
    private val seen = mutableSetOf<Pair<Boolean,Int>>()
    private val pending = ArrayDeque<AchievementNotice>()
    private val current = MutableStateFlow<AchievementNotice?>(null)
    val head = current.asStateFlow()

    @Synchronized fun offer(event: AchievementNotice) {
        if (!seen.add((event is AchievementNotice.Unlock) to event.id)) return
        pending.addLast(event)
        current.value = pending.first()
    }

    @Synchronized fun dismiss(event: AchievementNotice) {
        if (pending.firstOrNull() != event) return
        pending.removeFirst()
        current.value = pending.firstOrNull()
    }
}
