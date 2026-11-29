package net.dvmn2.buildtransferplugin.model;

/** How a transfer job ended. */
public enum TransferOutcome {
    /** Every queued chunk was handled. */
    COMPLETED,
    /** The job was cancelled by a command. */
    CANCELLED,
    /** The source or the target world was unloaded while the job ran. */
    WORLD_UNLOADED
}
