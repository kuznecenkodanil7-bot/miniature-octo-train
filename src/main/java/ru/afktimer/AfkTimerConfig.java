package ru.afktimer;

public final class AfkTimerConfig {
    /** Time without movement or camera rotation before AFK status. */
    public int afkAfterSeconds = 300;

    /** Broadcast "player is AFK" message to everyone. */
    public boolean broadcastWhenAfk = true;

    /** Broadcast "player is back" message to everyone. */
    public boolean broadcastWhenBack = true;

    /** Show AFK timer in the actionbar while a player is AFK. */
    public boolean showActionbarWhenAfk = true;

    /** Show countdown to AFK in the actionbar while a player is active. */
    public boolean showActionbarWhileActive = false;

    /** How often actionbar text is refreshed. */
    public int actionbarEverySeconds = 5;

    /** Small movement threshold to ignore tiny floating-point changes. */
    public double movementEpsilon = 0.01D;

    /** Small rotation threshold to ignore tiny camera changes. */
    public float rotationEpsilonDegrees = 1.0F;

    public void sanitize() {
        afkAfterSeconds = Math.max(5, afkAfterSeconds);
        actionbarEverySeconds = Math.max(1, actionbarEverySeconds);
        movementEpsilon = Math.max(0.0D, movementEpsilon);
        rotationEpsilonDegrees = Math.max(0.0F, rotationEpsilonDegrees);
    }
}
