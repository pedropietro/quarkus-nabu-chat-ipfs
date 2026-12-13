package io.github.pedropietro.nabuchat.discovery;

import io.ipfs.cid.Cid;
import io.ipfs.multihash.Multihash;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * The DHT key chat nodes meet at.
 *
 * <p>Every chat node announces itself as a provider of the same CID, so a provider lookup for it
 * lists other chat nodes. No block with that CID exists; the CID is only a meeting point.
 */
public final class Rendezvous {

    /** Name the rendezvous CID is derived from. Changing it splits the network. */
    public static final String NAME = "nabu-chat/public/v1";

    public static final Cid CID = cid(NAME);

    private Rendezvous() {
    }

    static Cid cid(String name) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8));
            return Cid.buildCidV1(Cid.Codec.Raw, Multihash.Type.sha2_256, hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
