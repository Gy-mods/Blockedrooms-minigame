package me.sirsz.blockedrooms.game;

public enum JoinResult {
    JOINED,
    /** Being edited, or never saved. */
    DISABLED,
    /** A game is running. */
    RUNNING,
    FULL,
    /** Already in this or another arena. */
    ALREADY_PLAYING
}
