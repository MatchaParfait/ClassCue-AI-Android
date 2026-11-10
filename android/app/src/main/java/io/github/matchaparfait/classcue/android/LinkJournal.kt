package io.github.matchaparfait.classcue.android

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.JsonObject
import com.google.gson.JsonParser

class LinkJournal(context: Context) : SQLiteOpenHelper(context, "classcue-link.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE entries (id TEXT PRIMARY KEY NOT NULL, payload TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    @Synchronized fun get(id: String): JsonObject? =
        readableDatabase.rawQuery("SELECT payload FROM entries WHERE id=?", arrayOf(id)).use {
            if (it.moveToFirst()) JsonParser.parseString(it.getString(0)).asJsonObject else null
        }
    @Synchronized fun put(id: String, value: JsonObject) {
        writableDatabase.insertWithOnConflict("entries", null, ContentValues().apply {
            put("id", id); put("payload", LinkProtocol.gson.toJson(value))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    @Synchronized fun remove(id: String) { writableDatabase.delete("entries", "id=?", arrayOf(id)) }
    @Synchronized fun entries(prefix: String): List<Pair<String, JsonObject>> =
        readableDatabase.rawQuery("SELECT id,payload FROM entries WHERE id LIKE ? ORDER BY id", arrayOf("$prefix%")).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0) to JsonParser.parseString(cursor.getString(1)).asJsonObject) }
        }
}
