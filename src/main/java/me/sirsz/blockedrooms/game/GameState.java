package me.sirsz.blockedrooms.game;

public enum GameState {
    /** Lobby, not enough players yet. */
    WAITING,
    /** Lobby countdown running. */
    STARTING,
    /** Players are in the maze; nobody can join until everyone has quit. */
    PLAYING
}
