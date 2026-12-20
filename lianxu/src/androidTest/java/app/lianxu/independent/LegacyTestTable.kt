package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase

/** Recreate a historical fixture on Android versions whose SQLite lacks DROP COLUMN. */
internal fun SQLiteDatabase.legacyTestTable(table: String, definition: String, vararg removed: String) {
    fun columns(name: String) = rawQuery("PRAGMA table_info($name)", null).use { rows ->
        buildList { while (rows.moveToNext()) add(rows.getString(1)) }
    }
    val old = "fixture_$table"
    beginTransaction()
    try {
        execSQL("CREATE TABLE $old($definition)")
        val kept = columns(old)
        val current = columns(table)
        check(current - removed.toSet() == kept && current.containsAll(removed.toList())) {
            "Unexpected $table schema: $current"
        }
        val names = kept.joinToString(",")
        execSQL("INSERT INTO $old($names) SELECT $names FROM $table")
        execSQL("DROP TABLE $table")
        execSQL("ALTER TABLE $old RENAME TO $table")
        setTransactionSuccessful()
    } finally {
        endTransaction()
    }
}
