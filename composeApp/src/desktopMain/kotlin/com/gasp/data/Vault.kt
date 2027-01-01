package com.gasp.data

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Creates only missing vault metadata and directories; never overwrites existing files. */
internal fun initializeVault(selected: Path): Path {
    require(Files.isDirectory(selected)) { "Папка хранилища недоступна" }
    val root = selected.toRealPath()
    val metadata = root.resolve("vault.json")
    if (Files.exists(metadata, NOFOLLOW_LINKS)) {
        require(Files.isRegularFile(metadata, NOFOLLOW_LINKS)) { "vault.json должен быть обычным файлом" }
        try {
            val data = Json.parseToJsonElement(Files.readString(metadata)).jsonObject
            require(data["schemaVersion"]?.jsonPrimitive?.intOrNull == 1)
            UUID.fromString(data.getValue("vaultId").jsonPrimitive.content)
            Instant.parse(data.getValue("createdAt").jsonPrimitive.content)
        } catch (e: Exception) {
            throw IllegalArgumentException("Некорректный или неподдерживаемый vault.json; файл не изменён", e)
        }
    } else {
        val data = buildJsonObject {
            put("schemaVersion", 1)
            put("vaultId", UUID.randomUUID().toString())
            put("createdAt", Instant.now().toString())
        }.toString().toByteArray(Charsets.UTF_8)
        FileChannel.open(metadata, CREATE_NEW, WRITE).use { file ->
            val bytes = ByteBuffer.wrap(data)
            while (bytes.hasRemaining()) file.write(bytes)
            file.force(true)
        }
    }
    for (name in listOf("collection", "templates", "themes", "trash", "backups")) {
        val path = root.resolve(name)
        if (!Files.exists(path, NOFOLLOW_LINKS)) Files.createDirectory(path)
        require(Files.isDirectory(path, NOFOLLOW_LINKS)) { "$name должен быть обычной папкой внутри хранилища" }
    }
    for (name in listOf("gasp.db", "gasp.db-wal", "gasp.db-shm")) {
        require(!Files.isSymbolicLink(root.resolve(name))) { "$name не может быть символической ссылкой" }
    }
    return root
}
