package com.filmviewer.standalone.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.filmviewer.standalone.data.model.AppNotification
import com.filmviewer.standalone.data.model.ContinueItem
import com.filmviewer.standalone.data.model.Profile
import com.filmviewer.standalone.data.model.SeriesWatch
import com.filmviewer.standalone.data.model.TitleSummary

class AppDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "filmviewer_standalone.db"
        private const val DB_VERSION = 1

        val AVATAR_COLORS = listOf(
            "#3D6BF5",
            "#F43F85",
            "#10B981",
            "#F97316",
            "#9333EA",
            "#06B6D4",
            "#E11D48",
            "#EAB308"
        )
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE profiles (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE COLLATE NOCASE,
                avatar_color TEXT NOT NULL DEFAULT '#3D6BF5',
                is_admin INTEGER NOT NULL DEFAULT 0,
                theme TEXT NOT NULL DEFAULT 'default',
                parental_control INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE favorites (
                profile_id INTEGER NOT NULL,
                title_id INTEGER NOT NULL,
                slug TEXT NOT NULL,
                name TEXT NOT NULL,
                media_type TEXT NOT NULL,
                poster_url TEXT NOT NULL DEFAULT '',
                year TEXT NOT NULL DEFAULT '',
                score TEXT NOT NULL DEFAULT '',
                added_at INTEGER NOT NULL,
                PRIMARY KEY (profile_id, title_id)
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE continue_watching (
                profile_id INTEGER NOT NULL,
                title_id INTEGER NOT NULL,
                episode_id INTEGER NOT NULL DEFAULT 0,
                slug TEXT NOT NULL,
                title_name TEXT NOT NULL,
                media_type TEXT NOT NULL,
                season INTEGER NOT NULL DEFAULT 0,
                episode INTEGER NOT NULL DEFAULT 0,
                episode_name TEXT NOT NULL DEFAULT '',
                poster_url TEXT NOT NULL DEFAULT '',
                position_sec INTEGER NOT NULL DEFAULT 0,
                duration_sec INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (profile_id, title_id, episode_id)
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE series_watches (
                profile_id INTEGER NOT NULL,
                title_id INTEGER NOT NULL,
                slug TEXT NOT NULL,
                name TEXT NOT NULL,
                poster_url TEXT NOT NULL DEFAULT '',
                last_season INTEGER NOT NULL DEFAULT 0,
                last_episode INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (profile_id, title_id)
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE notifications (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER NOT NULL,
                title_id INTEGER NOT NULL,
                slug TEXT NOT NULL,
                title_name TEXT NOT NULL,
                message TEXT NOT NULL,
                is_read INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE app_settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
        """.trimIndent())
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // ── Settings ────────────────────────────────────────────────────────────────

    @Synchronized
    fun getSetting(key: String, defaultValue: String = ""): String {
        readableDatabase.rawQuery(
            "SELECT value FROM app_settings WHERE key = ? LIMIT 1",
            arrayOf(key)
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) else defaultValue
        }
    }

    @Synchronized
    fun setSetting(key: String, value: String) {
        val cv = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        writableDatabase.insertWithOnConflict("app_settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ── Profiles ────────────────────────────────────────────────────────────────

    @Synchronized
    fun listProfiles(): List<Profile> {
        val out = mutableListOf<Profile>()
        readableDatabase.rawQuery(
            "SELECT id, name, avatar_color, is_admin, theme, parental_control, created_at FROM profiles ORDER BY is_admin DESC, id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out += Profile(
                    id = c.getLong(0),
                    name = c.getString(1),
                    avatarColor = c.getString(2),
                    isAdmin = c.getInt(3) == 1,
                    theme = c.getString(4),
                    parentalControl = c.getInt(5) == 1,
                    createdAt = c.getLong(6)
                )
            }
        }
        return out
    }

    @Synchronized
    fun getProfile(id: Long): Profile? {
        readableDatabase.rawQuery(
            "SELECT id, name, avatar_color, is_admin, theme, parental_control, created_at FROM profiles WHERE id = ? LIMIT 1",
            arrayOf(id.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return Profile(
                id = c.getLong(0),
                name = c.getString(1),
                avatarColor = c.getString(2),
                isAdmin = c.getInt(3) == 1,
                theme = c.getString(4),
                parentalControl = c.getInt(5) == 1,
                createdAt = c.getLong(6)
            )
        }
    }

    /**
     * Netflix-style zero-password profile creation:
     * - First profile created on the device is automatically Admin.
     * - All subsequent profiles start as Base users (`isAdmin = false`).
     */
    @Synchronized
    fun createProfile(name: String, avatarColor: String? = null, parentalControl: Boolean = false): Result<Profile> {
        val clean = name.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Inserisci un nome profilo"))
        if (clean.length > 28) return Result.failure(IllegalArgumentException("Nome troppo lungo (max 28 caratteri)"))

        val existing = listProfiles()
        if (existing.any { it.name.equals(clean, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("Esiste già un profilo con questo nome"))
        }

        val isFirst = existing.isEmpty()
        val chosenColor = avatarColor?.takeIf { it.isNotBlank() }
            ?: AVATAR_COLORS[existing.size % AVATAR_COLORS.size]
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("name", clean)
            put("avatar_color", chosenColor)
            put("is_admin", if (isFirst) 1 else 0)
            put("theme", "default")
            put("parental_control", if (!isFirst && parentalControl) 1 else 0)
            put("created_at", now)
        }
        val rowId = writableDatabase.insert("profiles", null, cv)
        if (rowId <= 0) return Result.failure(IllegalStateException("Errore creazione profilo"))
        return Result.success(
            Profile(
                id = rowId,
                name = clean,
                avatarColor = chosenColor,
                isAdmin = isFirst,
                theme = "default",
                parentalControl = !isFirst && parentalControl,
                createdAt = now
            )
        )
    }

    @Synchronized
    fun updateProfileTheme(profileId: Long, themeId: String) {
        val cv = ContentValues().apply { put("theme", themeId) }
        writableDatabase.update("profiles", cv, "id = ?", arrayOf(profileId.toString()))
    }

    @Synchronized
    fun setProfileAdmin(actorProfileId: Long, targetProfileId: Long, makeAdmin: Boolean): Result<Unit> {
        val actor = getProfile(actorProfileId) ?: return Result.failure(SecurityException("Profilo non trovato"))
        if (!actor.isAdmin) return Result.failure(SecurityException("Solo un Admin può modificare i ruoli"))
        val target = getProfile(targetProfileId) ?: return Result.failure(IllegalArgumentException("Profilo target non trovato"))
        if (!makeAdmin && target.isAdmin) {
            val adminCount = listProfiles().count { it.isAdmin }
            if (adminCount <= 1) {
                return Result.failure(IllegalStateException("Deve rimanere almeno un profilo Admin"))
            }
        }
        val cv = ContentValues().apply { put("is_admin", if (makeAdmin) 1 else 0) }
        writableDatabase.update("profiles", cv, "id = ?", arrayOf(targetProfileId.toString()))
        return Result.success(Unit)
    }

    @Synchronized
    fun updateProfileDetails(
        actorProfileId: Long,
        targetProfileId: Long,
        newName: String,
        newColor: String,
        parentalControl: Boolean
    ): Result<Unit> {
        val actor = getProfile(actorProfileId) ?: return Result.failure(SecurityException("Profilo non trovato"))
        if (!actor.isAdmin && actorProfileId != targetProfileId) {
            return Result.failure(SecurityException("Non autorizzato"))
        }
        val clean = newName.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Nome non valido"))
        val duplicate = listProfiles().any { it.id != targetProfileId && it.name.equals(clean, ignoreCase = true) }
        if (duplicate) return Result.failure(IllegalArgumentException("Nome profilo già usato"))
        val cv = ContentValues().apply {
            put("name", clean)
            put("avatar_color", newColor)
            put("parental_control", if (parentalControl) 1 else 0)
        }
        writableDatabase.update("profiles", cv, "id = ?", arrayOf(targetProfileId.toString()))
        return Result.success(Unit)
    }

    @Synchronized
    fun deleteProfile(actorProfileId: Long, targetProfileId: Long): Result<Unit> {
        val actor = getProfile(actorProfileId) ?: return Result.failure(SecurityException("Profilo non trovato"))
        if (!actor.isAdmin) return Result.failure(SecurityException("Solo un Admin può eliminare i profili"))
        if (actorProfileId == targetProfileId) {
            return Result.failure(IllegalStateException("Non puoi eliminare il profilo attualmente in uso"))
        }
        val target = getProfile(targetProfileId) ?: return Result.failure(IllegalArgumentException("Profilo non trovato"))
        if (target.isAdmin && listProfiles().count { it.isAdmin } <= 1) {
            return Result.failure(IllegalStateException("Impossibile eliminare l'unico Admin"))
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val arg = arrayOf(targetProfileId.toString())
            db.delete("favorites", "profile_id = ?", arg)
            db.delete("continue_watching", "profile_id = ?", arg)
            db.delete("series_watches", "profile_id = ?", arg)
            db.delete("notifications", "profile_id = ?", arg)
            db.delete("profiles", "id = ?", arg)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return Result.success(Unit)
    }

    // ── Favorites ───────────────────────────────────────────────────────────────

    @Synchronized
    fun listFavorites(profileId: Long): List<TitleSummary> {
        val out = mutableListOf<TitleSummary>()
        readableDatabase.rawQuery(
            "SELECT title_id, slug, name, media_type, poster_url, year, score FROM favorites WHERE profile_id = ? ORDER BY added_at DESC",
            arrayOf(profileId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += TitleSummary(
                    id = c.getLong(0),
                    slug = c.getString(1),
                    name = c.getString(2),
                    type = c.getString(3),
                    posterUrl = c.getString(4),
                    year = c.getString(5),
                    score = c.getString(6)
                )
            }
        }
        return out
    }

    @Synchronized
    fun isFavorite(profileId: Long, titleId: Long): Boolean {
        readableDatabase.rawQuery(
            "SELECT 1 FROM favorites WHERE profile_id = ? AND title_id = ? LIMIT 1",
            arrayOf(profileId.toString(), titleId.toString())
        ).use { c -> return c.moveToFirst() }
    }

    @Synchronized
    fun toggleFavorite(profileId: Long, item: TitleSummary): Boolean {
        return if (isFavorite(profileId, item.id)) {
            writableDatabase.delete(
                "favorites",
                "profile_id = ? AND title_id = ?",
                arrayOf(profileId.toString(), item.id.toString())
            )
            false
        } else {
            val cv = ContentValues().apply {
                put("profile_id", profileId)
                put("title_id", item.id)
                put("slug", item.slug)
                put("name", item.name)
                put("media_type", item.type)
                put("poster_url", item.displayImage)
                put("year", item.year)
                put("score", item.score)
                put("added_at", System.currentTimeMillis())
            }
            writableDatabase.insertWithOnConflict("favorites", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            true
        }
    }

    // ── Continue Watching ───────────────────────────────────────────────────────

    @Synchronized
    fun upsertProgress(item: ContinueItem) {
        val cv = ContentValues().apply {
            put("profile_id", item.profileId)
            put("title_id", item.titleId)
            put("episode_id", item.episodeId)
            put("slug", item.slug)
            put("title_name", item.titleName)
            put("media_type", item.mediaType)
            put("season", item.season)
            put("episode", item.episode)
            put("episode_name", item.episodeName)
            put("poster_url", item.posterUrl)
            put("position_sec", item.positionSec)
            put("duration_sec", item.durationSec)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("continue_watching", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun listContinueWatching(profileId: Long, limit: Int = 24): List<ContinueItem> {
        // Keep latest entry per title_id for the rail while preserving per-episode rows for episode bars
        val all = mutableListOf<ContinueItem>()
        readableDatabase.rawQuery(
            """
            SELECT profile_id, title_id, episode_id, slug, title_name, media_type, season, episode, episode_name, poster_url, position_sec, duration_sec, updated_at
            FROM continue_watching
            WHERE profile_id = ? AND position_sec >= 5
            ORDER BY updated_at DESC
            """.trimIndent(),
            arrayOf(profileId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val pos = c.getLong(10)
                val dur = c.getLong(11)
                if (dur > 0 && pos >= (dur * 0.96).toLong()) continue
                all += ContinueItem(
                    profileId = c.getLong(0),
                    titleId = c.getLong(1),
                    episodeId = c.getLong(2),
                    slug = c.getString(3),
                    titleName = c.getString(4),
                    mediaType = c.getString(5),
                    season = c.getInt(6),
                    episode = c.getInt(7),
                    episodeName = c.getString(8),
                    posterUrl = c.getString(9),
                    positionSec = pos,
                    durationSec = dur,
                    updatedAt = c.getLong(12)
                )
            }
        }
        return all.distinctBy { it.titleId }.take(limit)
    }

    @Synchronized
    fun getProgress(profileId: Long, titleId: Long, episodeId: Long = 0L): ContinueItem? {
        readableDatabase.rawQuery(
            """
            SELECT profile_id, title_id, episode_id, slug, title_name, media_type, season, episode, episode_name, poster_url, position_sec, duration_sec, updated_at
            FROM continue_watching
            WHERE profile_id = ? AND title_id = ? AND episode_id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(profileId.toString(), titleId.toString(), episodeId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return ContinueItem(
                profileId = c.getLong(0),
                titleId = c.getLong(1),
                episodeId = c.getLong(2),
                slug = c.getString(3),
                titleName = c.getString(4),
                mediaType = c.getString(5),
                season = c.getInt(6),
                episode = c.getInt(7),
                episodeName = c.getString(8),
                posterUrl = c.getString(9),
                positionSec = c.getLong(10),
                durationSec = c.getLong(11),
                updatedAt = c.getLong(12)
            )
        }
    }

    @Synchronized
    fun getEpisodeProgressMap(profileId: Long, titleId: Long): Map<Long, Pair<Long, Long>> {
        val map = mutableMapOf<Long, Pair<Long, Long>>()
        readableDatabase.rawQuery(
            "SELECT episode_id, position_sec, duration_sec FROM continue_watching WHERE profile_id = ? AND title_id = ?",
            arrayOf(profileId.toString(), titleId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                map[c.getLong(0)] = c.getLong(1) to c.getLong(2)
            }
        }
        return map
    }

    @Synchronized
    fun removeContinueItem(profileId: Long, titleId: Long) {
        writableDatabase.delete(
            "continue_watching",
            "profile_id = ? AND title_id = ?",
            arrayOf(profileId.toString(), titleId.toString())
        )
    }

    // ── Series Watches & Notifications ──────────────────────────────────────────

    @Synchronized
    fun isSeriesFollowed(profileId: Long, titleId: Long): Boolean {
        readableDatabase.rawQuery(
            "SELECT 1 FROM series_watches WHERE profile_id = ? AND title_id = ? LIMIT 1",
            arrayOf(profileId.toString(), titleId.toString())
        ).use { c -> return c.moveToFirst() }
    }

    @Synchronized
    fun toggleSeriesFollow(
        profileId: Long,
        titleId: Long,
        slug: String,
        name: String,
        posterUrl: String,
        lastSeason: Int,
        lastEpisode: Int
    ): Boolean {
        return if (isSeriesFollowed(profileId, titleId)) {
            writableDatabase.delete(
                "series_watches",
                "profile_id = ? AND title_id = ?",
                arrayOf(profileId.toString(), titleId.toString())
            )
            false
        } else {
            val cv = ContentValues().apply {
                put("profile_id", profileId)
                put("title_id", titleId)
                put("slug", slug)
                put("name", name)
                put("poster_url", posterUrl)
                put("last_season", lastSeason)
                put("last_episode", lastEpisode)
                put("updated_at", System.currentTimeMillis())
            }
            writableDatabase.insertWithOnConflict("series_watches", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            true
        }
    }

    @Synchronized
    fun listFollowedSeries(profileId: Long): List<SeriesWatch> {
        val out = mutableListOf<SeriesWatch>()
        readableDatabase.rawQuery(
            "SELECT profile_id, title_id, slug, name, poster_url, last_season, last_episode, updated_at FROM series_watches WHERE profile_id = ? ORDER BY updated_at DESC",
            arrayOf(profileId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += SeriesWatch(
                    profileId = c.getLong(0),
                    titleId = c.getLong(1),
                    slug = c.getString(2),
                    name = c.getString(3),
                    posterUrl = c.getString(4),
                    lastSeason = c.getInt(5),
                    lastEpisode = c.getInt(6),
                    updatedAt = c.getLong(7)
                )
            }
        }
        return out
    }

    @Synchronized
    fun updateSeriesWatermark(profileId: Long, titleId: Long, season: Int, episode: Int) {
        val cv = ContentValues().apply {
            put("last_season", season)
            put("last_episode", episode)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update(
            "series_watches",
            cv,
            "profile_id = ? AND title_id = ?",
            arrayOf(profileId.toString(), titleId.toString())
        )
    }

    @Synchronized
    fun addNotification(profileId: Long, titleId: Long, slug: String, titleName: String, message: String) {
        val cv = ContentValues().apply {
            put("profile_id", profileId)
            put("title_id", titleId)
            put("slug", slug)
            put("title_name", titleName)
            put("message", message)
            put("is_read", 0)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("notifications", null, cv)
    }

    @Synchronized
    fun listNotifications(profileId: Long, limit: Int = 50): List<AppNotification> {
        val out = mutableListOf<AppNotification>()
        readableDatabase.rawQuery(
            "SELECT id, profile_id, title_id, slug, title_name, message, is_read, created_at FROM notifications WHERE profile_id = ? ORDER BY created_at DESC LIMIT ?",
            arrayOf(profileId.toString(), limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += AppNotification(
                    id = c.getLong(0),
                    profileId = c.getLong(1),
                    titleId = c.getLong(2),
                    slug = c.getString(3),
                    titleName = c.getString(4),
                    message = c.getString(5),
                    isRead = c.getInt(6) == 1,
                    createdAt = c.getLong(7)
                )
            }
        }
        return out
    }

    @Synchronized
    fun unreadNotificationCount(profileId: Long): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM notifications WHERE profile_id = ? AND is_read = 0",
            arrayOf(profileId.toString())
        ).use { c -> return if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    @Synchronized
    fun markAllNotificationsRead(profileId: Long) {
        val cv = ContentValues().apply { put("is_read", 1) }
        writableDatabase.update("notifications", cv, "profile_id = ?", arrayOf(profileId.toString()))
    }
}
