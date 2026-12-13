package io.github.pedropietro.nabuchat.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.libp2p.core.PeerId;
import io.libp2p.core.crypto.KeyKt;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Base64;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IdentityKeyFileTest {

    @TempDir
    Path dir;

    @Test
    void createsTheKeyOnceAndReusesIt() throws Exception {
        Path path = dir.resolve("nested/identity.key");
        String first = new IdentityKeyFile(path).loadOrCreate();
        String second = new IdentityKeyFile(path).loadOrCreate();

        assertEquals(first, second);
        var key = KeyKt.unmarshalPrivateKey(Base64.getDecoder().decode(first));
        assertTrue(PeerId.fromPubKey(key.publicKey()).toBase58().startsWith("12D3KooW"), "Ed25519 Peer ID");
        if (Files.getFileAttributeView(path, java.nio.file.attribute.PosixFileAttributeView.class) != null) {
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(path));
        }
    }

    @Test
    void refusesACorruptFile() throws Exception {
        Path path = dir.resolve("identity.key");
        Files.writeString(path, "not a key");

        assertThrows(IllegalStateException.class, () -> new IdentityKeyFile(path).loadOrCreate());
    }
}
