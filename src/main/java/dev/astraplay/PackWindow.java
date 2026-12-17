package dev.astraplay;

/** Only the group being edited pauses its actions. */
interface PackWindow {
    boolean belongs(Session group);
}
