package io.openbox.vpn.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Lightweight SQLite store for profiles and subscriptions.
 * Avoids Room/KSP build overhead while encrypting ovpn_uri payloads with Android Keystore.
 */
class ProfileStore(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE profiles (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                group_name TEXT NOT NULL,
                server TEXT NOT NULL,
                port INTEGER NOT NULL,
                proto TEXT NOT NULL,
                ovpn_uri_enc TEXT NOT NULL,
                subscription_id TEXT,
                last_latency_ms INTEGER,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE subscriptions (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                url TEXT NOT NULL,
                last_updated_at INTEGER NOT NULL,
                profile_count INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun getAllProfiles(): List<OpenBoxProfile> {
        val list = mutableListOf<OpenBoxProfile>()
        readableDatabase.rawQuery(
            "SELECT id, name, group_name, server, port, proto, ovpn_uri_enc, subscription_id, last_latency_ms, created_at FROM profiles ORDER BY created_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val enc = c.getString(6)
                val uri = runCatching { KeystoreCrypto.decrypt(enc) }
                    .onFailure { android.util.Log.e("ProfileStore", "Failed to decrypt profile ${c.getString(0)}", it) }
                    .getOrNull() ?: continue
                list.add(
                    OpenBoxProfile(
                        id = c.getString(0),
                        name = c.getString(1),
                        group = c.getString(2),
                        server = c.getString(3),
                        port = c.getInt(4),
                        proto = c.getString(5),
                        ovpnUri = uri,
                        subscriptionId = if (c.isNull(7)) null else c.getString(7),
                        lastLatencyMs = if (c.isNull(8)) null else c.getInt(8),
                        createdAt = c.getLong(9)
                    )
                )
            }
        }
        return list
    }

    fun upsertProfile(p: OpenBoxProfile) {
        val cv = ContentValues().apply {
            put("id", p.id)
            put("name", p.name)
            put("group_name", p.group)
            put("server", p.server)
            put("port", p.port)
            put("proto", p.proto)
            put("ovpn_uri_enc", KeystoreCrypto.encrypt(p.ovpnUri))
            put("subscription_id", p.subscriptionId)
            if (p.lastLatencyMs != null) put("last_latency_ms", p.lastLatencyMs) else putNull("last_latency_ms")
            put("created_at", p.createdAt)
        }
        writableDatabase.insertWithOnConflict("profiles", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun updateLatency(id: String, latencyMs: Int) {
        val cv = ContentValues().apply { put("last_latency_ms", latencyMs) }
        writableDatabase.update("profiles", cv, "id = ?", arrayOf(id))
    }

    fun deleteProfile(id: String) {
        writableDatabase.delete("profiles", "id = ?", arrayOf(id))
    }

    fun deleteAllProfiles() {
        writableDatabase.delete("profiles", null, null)
    }

    fun deleteNonSystemProfiles(systemSubId: String) {
        writableDatabase.delete(
            "profiles",
            "subscription_id IS NULL OR subscription_id != ?",
            arrayOf(systemSubId)
        )
    }

    fun deleteProfilesForSubscription(subscriptionId: String) {
        writableDatabase.delete("profiles", "subscription_id = ?", arrayOf(subscriptionId))
    }

    fun replaceProfilesForSubscription(subscriptionId: String, profiles: List<OpenBoxProfile>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("profiles", "subscription_id = ?", arrayOf(subscriptionId))
            for (p in profiles) {
                val cv = ContentValues().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("group_name", p.group)
                    put("server", p.server)
                    put("port", p.port)
                    put("proto", p.proto)
                    put("ovpn_uri_enc", KeystoreCrypto.encrypt(p.ovpnUri))
                    put("subscription_id", subscriptionId)
                    putNull("last_latency_ms")
                    put("created_at", p.createdAt)
                }
                db.insert("profiles", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getAllSubscriptions(): List<SubscriptionItem> {
        val list = mutableListOf<SubscriptionItem>()
        readableDatabase.rawQuery(
            "SELECT id, name, url, last_updated_at, profile_count FROM subscriptions ORDER BY name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    SubscriptionItem(
                        id = c.getString(0),
                        name = c.getString(1),
                        url = c.getString(2),
                        lastUpdatedAt = c.getLong(3),
                        profileCount = c.getInt(4)
                    )
                )
            }
        }
        return list
    }

    fun upsertSubscription(sub: SubscriptionItem) {
        val cv = ContentValues().apply {
            put("id", sub.id)
            put("name", sub.name)
            put("url", sub.url)
            put("last_updated_at", sub.lastUpdatedAt)
            put("profile_count", sub.profileCount)
        }
        writableDatabase.insertWithOnConflict("subscriptions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteSubscription(id: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("profiles", "subscription_id = ?", arrayOf(id))
            db.delete("subscriptions", "id = ?", arrayOf(id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private const val DB_NAME = "openbox.db"
        private const val DB_VERSION = 1
    }
}
