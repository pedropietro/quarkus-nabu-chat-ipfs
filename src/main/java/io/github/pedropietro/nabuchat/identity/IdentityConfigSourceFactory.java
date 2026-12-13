package io.github.pedropietro.nabuchat.identity;

import io.smallrye.config.ConfigSourceContext;
import io.smallrye.config.ConfigSourceFactory;
import io.smallrye.config.ConfigValue;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import org.eclipse.microprofile.config.spi.ConfigSource;

/**
 * Gives the embedded node a stable identity across restarts.
 *
 * <p>The Peer ID is the chat identity, so it should not change every time the app starts. This
 * factory supplies {@code quarkus.ipfs.identity-private-key} from a key file, creating the file on
 * first use. Setting that property anywhere else wins, because this source has a low ordinal.
 *
 * <p>{@code nabu-chat.identity.file} picks the file (default {@code ~/.nabu-chat/identity.key});
 * {@code nabu-chat.identity.persist=false} turns persistence off and the extension then generates
 * a new identity on every start.
 */
public class IdentityConfigSourceFactory implements ConfigSourceFactory {

    static final String PERSIST = "nabu-chat.identity.persist";
    static final String FILE = "nabu-chat.identity.file";

    @Override
    public Iterable<ConfigSource> getConfigSources(ConfigSourceContext context) {
        ConfigValue persist = context.getValue(PERSIST);
        if (persist != null && persist.getValue() != null && !Boolean.parseBoolean(persist.getValue())) {
            return List.of();
        }
        ConfigValue file = context.getValue(FILE);
        Path path = file != null && file.getValue() != null && !file.getValue().isBlank()
                ? Path.of(file.getValue())
                : Path.of(System.getProperty("user.home"), ".nabu-chat", "identity.key");
        return List.of(new IdentityConfigSource(new IdentityKeyFile(path)));
    }

    @Override
    public OptionalInt getPriority() {
        return OptionalInt.of(50);
    }
}
