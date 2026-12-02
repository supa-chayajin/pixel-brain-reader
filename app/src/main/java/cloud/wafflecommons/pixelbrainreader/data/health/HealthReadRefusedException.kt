package cloud.wafflecommons.pixelbrainreader.data.health

/**
 * Health Connect refused a read (13.6, SM1): the app wasn't on screen — Health Connect answers a
 * foreground app only — or no grant is left. The zeros it would give are refusals, not
 * measurements: nothing read with it may be written to the vault.
 */
class HealthReadRefusedException : IllegalStateException("Health Connect refused the read")
