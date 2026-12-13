package io.github.pedropietro.nabuchat.discovery;

import io.github.pedropietro.nabuchat.config.ChatConfig;
import io.libp2p.core.multiformats.Multiaddr;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.peergos.EmbeddedIpfs;

/**
 * Addresses other nodes can dial to reach this one: shown in the UI and announced in the DHT.
 *
 * <p>The swarm listens on a wildcard address ({@code /ip4/0.0.0.0}, reported by libp2p as
 * {@code /ip6/::} on dual-stack hosts), which nobody can dial. It is replaced by this machine's IPv4
 * addresses, after any public address configured in {@code nabu-chat.discovery.announce}.
 */
@ApplicationScoped
public class NodeAddresses {

    @Inject
    EmbeddedIpfs ipfs;

    @Inject
    ChatConfig config;

    /** Dialable addresses without the {@code /p2p/<peer id>} suffix. */
    public List<String> dialable() {
        List<String> listen = ipfs.node.listenAddresses().stream().map(Multiaddr::toString).toList();
        return dialable(config.discovery().announce().orElse(List.of()), listen, localIpv4Addresses());
    }

    /** Dialable addresses ending in {@code /p2p/<peer id>}, ready to paste into another node. */
    public List<String> shareable() {
        String suffix = "/p2p/" + ipfs.node.getPeerId().toBase58();
        return dialable().stream().map(address -> address + suffix).toList();
    }

    /** The {@link #dialable()} addresses as multiaddrs, for DHT announcements. */
    public List<Multiaddr> announced() {
        return dialable().stream().map(Multiaddr::fromString).toList();
    }

    /**
     * Configured addresses first, then the listen addresses with each wildcard replaced by one
     * address per local IPv4. A dual-stack socket bound to the IPv4 wildcard still accepts IPv4.
     */
    static List<String> dialable(List<String> configured, List<String> listen, List<String> localIpv4) {
        Set<String> result = new LinkedHashSet<>();
        for (String address : configured) {
            result.add(withoutPeerId(address.strip()));
        }
        for (String address : listen) {
            address = withoutPeerId(address);
            String rest = wildcardSuffix(address);
            if (rest == null) {
                result.add(address);
            } else {
                for (String ip : localIpv4) {
                    result.add("/ip4/" + ip + rest);
                }
            }
        }
        result.remove("");
        return new ArrayList<>(result);
    }

    private static String withoutPeerId(String address) {
        int p2p = address.indexOf("/p2p/");
        return p2p < 0 ? address : address.substring(0, p2p);
    }

    /** What follows the IP of a wildcard address, such as {@code /tcp/4001}, or null. */
    private static String wildcardSuffix(String address) {
        for (String wildcard : List.of("/ip4/0.0.0.0/", "/ip6/::/")) {
            if (address.startsWith(wildcard)) {
                return address.substring(wildcard.length() - 1);
            }
        }
        return null;
    }

    private static List<String> localIpv4Addresses() {
        List<String> ips = new ArrayList<>();
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp()) {
                    continue;
                }
                for (InetAddress address : Collections.list(nic.getInetAddresses())) {
                    if (address instanceof Inet4Address) {
                        ips.add(address.getHostAddress());
                    }
                }
            }
        } catch (SocketException e) {
            ips.add("127.0.0.1");
        }
        // Non-loopback first: those are the ones another machine can use.
        ips.sort((a, b) -> Boolean.compare(a.startsWith("127."), b.startsWith("127.")));
        if (ips.isEmpty()) {
            ips.add("127.0.0.1");
        }
        return ips;
    }
}
