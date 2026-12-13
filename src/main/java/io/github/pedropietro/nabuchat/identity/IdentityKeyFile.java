package io.github.pedropietro.nabuchat.identity;

import io.libp2p.core.crypto.KeyKt;
import io.libp2p.crypto.keys.Ed25519Kt;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Base64;

/**
 * A file that holds the node's private key, in the base64 protobuf form that
 * {@code quarkus.ipfs.identity-private-key} expects.
 */
public record IdentityKeyFile(Path path) {

    /** Reads the key, creating a new Ed25519 key with owner-only permissions if the file is missing. */
    public String loadOrCreate() {
        try {
            if (Files.exists(path)) {
                return read();
            }
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            String key = Base64.getEncoder()
                    .encodeToString(KeyKt.marshalPrivateKey(Ed25519Kt.generateEd25519KeyPair().getFirst()));
            try {
                Files.writeString(path, key + "\n", StandardCharsets.US_ASCII, StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE);
            } catch (FileAlreadyExistsException raced) {
                return read();
            }
            restrictPermissions();
            return key;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read or create the identity key file " + path, e);
        }
    }

    private String read() throws IOException {
        String key = Files.readString(path, StandardCharsets.US_ASCII).strip();
        try {
            KeyKt.unmarshalPrivateKey(Base64.getDecoder().decode(key));
        } catch (RuntimeException e) {
            throw new IllegalStateException("The identity key file " + path + " does not hold a valid key", e);
        }
        return key;
    }

    private void restrictPermissions() {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException e) {
            // Not a POSIX file system (Windows): keep the default permissions.
        }
    }
}
