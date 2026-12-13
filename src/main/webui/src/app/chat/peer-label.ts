/** Short form of a Peer ID for display: the last 6 characters, which are the most distinctive. */
export function shortPeerId(peerId: string): string {
  return peerId.length > 8 ? `…${peerId.slice(-6)}` : peerId;
}
