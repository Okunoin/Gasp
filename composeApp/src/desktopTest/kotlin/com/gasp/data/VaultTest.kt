package com.gasp.data

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VaultTest {
    @Test fun createsAndReopensWithoutReplacingMetadata() {
        val root = Files.createTempDirectory("gasp-vault-")
        assertEquals(root.toRealPath(), initializeVault(root))
        val original = Files.readAllBytes(root.resolve("vault.json"))
        for (name in listOf("collection", "templates", "themes", "trash", "backups")) assertTrue(Files.isDirectory(root.resolve(name)))
        initializeVault(root)
        assertContentEquals(original, Files.readAllBytes(root.resolve("vault.json")))
    }

    @Test fun rejectsInvalidMetadataWithoutReplacingIt() {
        val root = Files.createTempDirectory("gasp-vault-invalid-")
        val metadata = root.resolve("vault.json")
        val original = "existing invalid content".toByteArray()
        Files.write(metadata, original)
        assertFailsWith<IllegalArgumentException> { initializeVault(root) }
        assertContentEquals(original, Files.readAllBytes(metadata))
    }

    @Test fun rejectsSymlinkedVaultSubdirectory() {
        val root = Files.createTempDirectory("gasp-vault-link-")
        val outside = Files.createTempDirectory("gasp-vault-outside-")
        try { Files.createSymbolicLink(root.resolve("collection"), outside) }
        catch (_: UnsupportedOperationException) { return }
        catch (_: java.nio.file.FileSystemException) { return }
        catch (_: SecurityException) { return }
        assertFailsWith<IllegalArgumentException> { initializeVault(root) }
        assertTrue(Files.isDirectory(outside))
    }
}
