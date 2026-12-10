package me.sirsz.blockedrooms.game;

/** The things lurking in the maze. All of them catch a player by touching them. */
public enum MonsterKind {
    /** Walks the hallways, runs at anyone it sees. */
    SKELETON,
    /** A mannequin wearing a player's skin, with their name misspelled; moves like a skeleton. */
    MIMIC,
    /** Skeleton skull on an armor stand: frozen while anyone looks at it, very fast when nobody does. */
    ARMOR_STAND
}
