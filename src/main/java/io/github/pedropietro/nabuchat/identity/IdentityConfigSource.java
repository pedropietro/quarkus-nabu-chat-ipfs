package io.github.pedropietro.nabuchat.identity;

import java.util.Map;
import java.util.Set;
import org.eclipse.microprofile.config.spi.ConfigSource;

/**
 * Supplies the node's private key from {@link IdentityKeyFile}, reading or creating the file only
 * when the key is first asked for.
 */
final class IdentityConfigSource implements ConfigSource {

    static final String KEY_PROPERTY = "quarkus.ipfs.identity-private-key";

    private final IdentityKeyFile keyFile;
    private volatile String key;

    IdentityConfigSource(IdentityKeyFile keyFile) {
        this.keyFile = keyFile;
    }

    /**
     * Lists no names, so that tools which scan every property (such as the Quarkus build) do not
     * create the key file. The key is served only to a direct lookup.
     */
    @Override
    public Set<String> getPropertyNames() {
        return Set.of();
    }

    @Override
    public Map<String, String> getProperties() {
        return Map.of();
    }

    @Override
    public String getValue(String propertyName) {
        if (!KEY_PROPERTY.equals(propertyName)) {
            return null;
        }
        String value = key;
        if (value == null) {
            synchronized (this) {
                if (key == null) {
                    key = keyFile.loadOrCreate();
                }
                value = key;
            }
        }
        return value;
    }

    @Override
    public int getOrdinal() {
        // Below application.properties (250), environment (300) and system properties (400).
        return 150;
    }

    @Override
    public String getName() {
        return "nabu-chat identity file " + keyFile.path();
    }
}
