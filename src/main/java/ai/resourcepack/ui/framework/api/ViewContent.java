package ai.resourcepack.ui.framework.api;

/**
 * What a fullscreen view shows, and what the seated player does with it. Every method runs on the
 * server thread. Pixel coordinates are canvas pixels from the top-left.
 */
public interface ViewContent {
    /**
     * The view's picture. Asked every tick; the same canvas for the life of the view is usual. Must not be null
     * when the view opens (its size is the view's); after that, null sends nothing new, and a view not switched to
     * yet waits for its first picture (a few seconds at most) rather than switching to a blank one.
     */
    Canvas canvas();

    /**
     * Keep the player's real entity visible and damageable while this view is open. Requires an overlay
     * that can stay at the player's own position. Opening fails if only a seated view is available.
     */
    default boolean keepPlayerTargetable() { return false; }

    /**
     * Keep vanilla motion and render an overlay over the live world (Minecraft 26.3).
     * Requires a resource pack with moving overlay support and an overlay view.
     */
    default boolean preservePlayerPhysics() { return false; }

    /** A moving overlay's first map data has been written to the connection. Return false to cancel before switching. */
    default boolean beforeMovingViewShown(View view) { return true; }

    /** The pointer moved to (x, y). */
    default void pointer(View view, int x, int y) {}

    default void click(View view, int x, int y, Click click) {}

    /** The wheel turned by [notches] (positive is down). */
    default void scroll(View view, int x, int y, int notches) {}

    default void key(View view, Key key, boolean down) {}

    /** The player typed [text] into chat while seated (it is not sent to chat). */
    default void chat(View view, String text) {}

    /** The view is gone; the player is back where they were. */
    default void closed(View view, CloseReason reason) {}
}
