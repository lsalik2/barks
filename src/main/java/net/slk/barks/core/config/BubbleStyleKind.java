package net.slk.barks.core.config;

/**
 * The bubble look a player can pick in the client config, in the options screen's order. A config naming a look Barks
 * doesn't know, such as the Name tag style 0.14.0 removed, loads as {@link #DEFAULT}.
 */
public enum BubbleStyleKind {
    DEFAULT,
    SILVER,
    TOOLTIP,
    PIXEL,
    PANEL,
    PARCHMENT,
    MARBLE,
    GILDED
}
