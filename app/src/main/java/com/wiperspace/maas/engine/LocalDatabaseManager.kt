package com.wiperspace.maas.engine

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
data class QueryResult(
    val success: Boolean,
    val columns: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    val affectedRows: Int = 0,
    val errorMessage : String? = null,
    val executionTimeMs: Long = 0L
)
data class RedisEntry(
    val key: String,
    val value: String,
    val expiresAt: Long = 0L,
    val type: String = "string"
) {
    val isExpired: Boolean
        get() = expiresAt > 0 && System.currentTimeMillis() > expiresAt
}

data class DatabaseCredentials(
    val username: String = "maas_admin",
    val passwordToken: String,
    val databaseName: String = "main.db",
    val endpointPath: String = "/api/v1/sql",
    val localPort: Int = 8080
)

class LocalDatabaseManager(private val context: Context, private val storageManager: MaaSStorageManager) {
    private val prefs = context.getSharedPreferences("maas_db_prefs", Context.MODE_PRIVATE)
    private val redisStore = java.util.concurrent.ConcurrentHashMap<String, RedisEntry>()
    private val ioScope = CoroutineScope(Dispatchers.IO)
    @Volatile
    private var dbInitialized = false

    init {
        ioScope.launch {
            ensureInitialized()
        }
    }

    @Synchronized
    private fun ensureInitialized() {
        if (dbInitialized) return
        storageManager.ensureDirs()
        ensurePasswordExists()
        initDefaultDatabase()
        dbInitialized = true
    }

    private fun ensurePasswordExists(): String {
        var pwd = prefs.getString("db_password", null)
        if (pwd.isNullOrBlank()) {
            pwd = "maas_sec_" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16)
            prefs.edit().putString("db_password", pwd).apply()
        }
        return pwd
    }

    fun getDatabaseCredentials(): DatabaseCredentials {
        val pwd = ensurePasswordExists()
        return DatabaseCredentials(
            username = "maas_admin",
            passwordToken = pwd,
            databaseName = "main.db"
        )
    }

    fun regenerateDatabasePassword(): String {
        val newPwd = "maas_sec_" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16)
        prefs.edit().putString("db_password", newPwd).apply()
        return newPwd
    }

    fun verifyAuthToken(headerValue: String?): Boolean {
        if (headerValue.isNullOrBlank()) return false
        val token = when {
            headerValue.startsWith("Bearer ", ignoreCase = true) -> headerValue.substring(7).trim()
            headerValue.startsWith("Basic ", ignoreCase = true) -> {
                try {
                    val decoded = String(android.util.Base64.decode(headerValue.substring(6).trim(), android.util.Base64.DEFAULT))
                    decoded.substringAfter(":", "")
                } catch (_: Exception) { "" }
            }
            else -> headerValue.trim()
        }
        val actual = ensurePasswordExists()
        return token == actual
    }

    fun getPhpCurlSnippet(baseUrl: String): String {
        val creds = getDatabaseCredentials()
        return """
        <?php
        function maas_query(${"$"}sql, ${"$"}db = '${creds.databaseName}') {
            ${"$"}url = '$baseUrl${creds.endpointPath}';
            ${"$"}token = '${creds.passwordToken}';

            ${"$"}ch = curl_init(${"$"}url);
            curl_setopt(${"$"}ch, CURLOPT_RETURNTRANSFER, true);
            curl_setopt(${"$"}ch, CURLOPT_POST, true);
            curl_setopt(${"$"}ch, CURLOPT_POSTFIELDS, json_encode([
                'sql' => ${"$"}sql,
                'database' => ${"$"}db
            ]));
            curl_setopt(${"$"}ch, CURLOPT_HTTPHEADER, [
                'Authorization: Bearer ' . ${"$"}token,
                'Content-Type: application/json'
            ]);

            ${"$"}response = curl_exec(${"$"}ch);
            curl_close(${"$"}ch);
            return json_decode(${"$"}response, true);
        }

        ${"$"}result = maas_query("SELECT * FROM users LIMIT 10;");
        print_r(${"$"}result['rows']);
        ?>
        """.trimIndent()
    }

    fun getPythonSnippet(baseUrl: String): String {
        val creds = getDatabaseCredentials()
        return """
        import requests

        def maas_sql(query, database="${creds.databaseName}"):
            url = "$baseUrl${creds.endpointPath}"
            headers = {
                "Authorization": "Bearer ${creds.passwordToken}",
                "Content-Type": "application/json"
            }
            res = requests.post(url, json={"sql": query, "database": database}, headers=headers)
            return res.json()

        print(maas_sql("SELECT * FROM users;"))
        """.trimIndent()
    }

    fun getCurlSnippet(baseUrl: String): String {
        val creds = getDatabaseCredentials()
        return """curl -X POST $baseUrl${creds.endpointPath} \
  -H "Authorization: Bearer ${creds.passwordToken}" \
  -H "Content-Type: application/json" \
  -d '{"sql": "SELECT * FROM users LIMIT 10;"}'"""
    }

    private fun initDefaultDatabase() {
        val defaultDbFile = File(storageManager.databasesDir, "main.db")
        if (!defaultDbFile.exists()) {
            try {
                val db = SQLiteDatabase.openOrCreateDatabase(defaultDbFile, null)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS users (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL,
                        email TEXT UNIQUE NOT NULL,
                        Created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    );
                    """.trimIndent()
                )
                db.execSQL("INSERT INTO users (name, email) VALUES ('Adminstrator', 'admin@example.com');")
                db.close()
            } catch (_: Exception) {}
        }
    }

    fun getTables(dbName: String): List<String> {
        ensureInitialized()
        val dbFile = File(storageManager.databasesDir, dbName)
        if (!dbFile.exists()) return emptyList()
        val tables = mutableListOf<String>()
        try {
            val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
            val cursor = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'android_%' AND name NOT LIKE 'sqlite_%'",
                null
            )
            while (cursor.moveToNext()) {
                tables.add(cursor.getString(0))
            }
            cursor.close()
            db.close()
        } catch (_: Exception) {}
        return tables
    }

    fun executeSql(dbName: String, sql: String): QueryResult {
        ensureInitialized()
        val startTime = System.currentTimeMillis()
        val cleanName = File(dbName).name.replace("[^a-zA-Z0-9._-]".toRegex(), "")
        val safeName = if (cleanName.endsWith(".db") || cleanName.endsWith(".sqlite")) cleanName else "$cleanName.db"
        val dbFile = File(storageManager.databasesDir, safeName)
        if (!dbFile.canonicalPath.startsWith(storageManager.databasesDir.canonicalPath)) {
            return QueryResult(
                success = false,
                errorMessage = "Access denied: Invalid database path",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
        if (!dbFile.exists() && !sql.trim().uppercase().startsWith("CREATE")) {
            return QueryResult(success = false, errorMessage = "Database '$dbName' not found")
        }
        var db: SQLiteDatabase? = null
        var cursor: Cursor? = null
        return try {
            db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            val trimmedSql = sql.trim()
            val isSelect = trimmedSql.startsWith(
                "SELECT",
                ignoreCase = true
            ) || trimmedSql.startsWith(
                "PRAGMA",
                ignoreCase = true
            ) || trimmedSql.startsWith("EXPLAIN", ignoreCase = true)

            if (isSelect) {
                cursor = db.rawQuery(trimmedSql, null)
                val columns = cursor.columnNames.toList()
                val rows = mutableListOf<List<String>>()
                while (cursor.moveToNext() && rows.size < 100) {
                    val row = mutableListOf<String>()
                    for (i in 0 until cursor.columnCount) {
                        row.add(cursor.getString(i) ?: "NULL")
                    }
                    rows.add(row)
                }
                val duration = System.currentTimeMillis() - startTime
                QueryResult(
                    success = true,
                    columns = columns,
                    rows = rows,
                    affectedRows = rows.size,
                    executionTimeMs = duration
                )
            } else {
                db.execSQL(trimmedSql)
                val duration = System.currentTimeMillis() - startTime
                QueryResult(success = true, affectedRows = 1, executionTimeMs = duration)
            }
        } catch (e: Exception) {
            QueryResult(
                success = false,
                errorMessage = e.message,
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } finally {
            cursor?.close()
            db?.close()
        }
    }

    fun redisSet(key: String, value: String, ttlSeconds: Long = 0L) {
        val expires = if (ttlSeconds > 0) System.currentTimeMillis() + (ttlSeconds * 1000) else 0L
        redisStore[key] = RedisEntry(key = key, value = value, expiresAt = expires)
    }

    fun redisGet(key: String): String? {
        val entry = redisStore[key] ?: return null
        if (entry.isExpired) {
            redisStore.remove(key)
            return null
        }
        return entry.value
    }

    fun redisDelete(key: String): Boolean {
        return redisStore.remove(key) != null
    }

    fun redisGetAll(): List<RedisEntry> {
        val now = System.currentTimeMillis()
        redisStore.entries.removeIf { it.value.expiresAt in 1 until now }
        return redisStore.values.toList().sortedBy { it.key }
    }

    fun listDatabases(): List<String> {
        ensureInitialized()
        return storageManager.databasesDir.listFiles { file -> file.extension == "db" || file.extension == "sqlite" }
            ?.map { it.name } ?: emptyList()
    }
}
