package io.github.pedropietro.nabuchat.web;

import io.quarkus.qute.TemplateExtension;

/** How the page shows Peer IDs. */
public final class PeerLabel {

    private PeerLabel() {
    }

    /**
     * Short form of a Peer ID for display: the last 6 characters, which are the most distinctive. Also
     * available in templates as {@code peerId.shortPeerId}.
     */
    @TemplateExtension
    public static String shortPeerId(String peerId) {
        return peerId.length() > 8 ? "…" + peerId.substring(peerId.length() - 6) : peerId;
    }
}
