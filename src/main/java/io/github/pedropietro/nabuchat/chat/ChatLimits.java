package io.github.pedropietro.nabuchat.chat;

/** Limits every node applies to the messages it sends and relays. */
public final class ChatLimits {

    /** Longest accepted message text, in characters. */
    public static final int MAX_TEXT_LENGTH = 2000;

    /** Longest accepted nickname, in characters. */
    public static final int MAX_NICKNAME_LENGTH = 32;

    /** Largest accepted payload on the wire, in bytes. */
    public static final int MAX_PAYLOAD_BYTES = 16 * 1024;

    private ChatLimits() {
    }

    /**
     * Normalizes a nickname: trims it and treats blank as no nickname.
     *
     * @throws IllegalArgumentException if the nickname is too long or contains control characters
     */
    public static String normalizeNickname(String nickname) {
        if (nickname == null) {
            return null;
        }
        String trimmed = nickname.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_NICKNAME_LENGTH) {
            throw new IllegalArgumentException("Nickname must have at most " + MAX_NICKNAME_LENGTH + " characters");
        }
        if (trimmed.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Nickname must not contain control characters");
        }
        return trimmed;
    }

    /**
     * Validates message text before sending.
     *
     * @throws IllegalArgumentException if the text is blank or too long
     */
    public static String validateText(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Message text must not be blank");
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("Message text must have at most " + MAX_TEXT_LENGTH + " characters");
        }
        return text;
    }
}
