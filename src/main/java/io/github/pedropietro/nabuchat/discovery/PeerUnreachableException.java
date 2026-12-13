package io.github.pedropietro.nabuchat.discovery;

/** A peer could not be dialled. */
public class PeerUnreachableException extends RuntimeException {

    public PeerUnreachableException(String peer, Throwable cause) {
        super("Could not connect to " + peer, cause);
    }
}
