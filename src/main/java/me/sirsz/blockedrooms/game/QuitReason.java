package me.sirsz.blockedrooms.game;

public enum QuitReason {
    /** /brooms quit: in proxy mode the player goes back to the server they came from. */
    COMMAND,
    /** Caught by a skeleton or died: out of the game (and back to where they came from, in proxy mode). */
    ELIMINATED,
    /** Survived every round: same way out as {@link #ELIMINATED}. */
    WON,
    /** Left the server. */
    DISCONNECT,
    /** The plugin is stopping. */
    SHUTDOWN;

    /** Does the player leave the game server too (proxy mode)? */
    public boolean sendsBack() {
        return this == COMMAND || this == ELIMINATED || this == WON;
    }
}
