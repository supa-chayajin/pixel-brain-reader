package cloud.wafflecommons.pixelbrainreader.data.games.xbox

import cloud.wafflecommons.pixelbrainreader.data.games.AchievementSetFile
import cloud.wafflecommons.pixelbrainreader.data.games.XboxTitleState

/** When a title's achievements file ([AchievementSetFile], 13.3) is read again (pure). */
object XboxAchievements {

    /** True when the title's achievements need reading: it has some, and its file is missing or counts other earned achievements or gamerscore than titlehub. */
    fun moved(title: XboxTitleState, file: AchievementSetFile?): Boolean {
        if (title.achievementSource <= 0) return false
        if (file == null) return true
        val earned = title.currentAchievements
        val score = title.currentGamerscore
        return (earned != null && file.earnedCount != earned) || (score != null && file.earnedGamerscore != score)
    }
}
