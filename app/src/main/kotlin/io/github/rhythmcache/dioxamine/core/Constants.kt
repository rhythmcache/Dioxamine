package io.github.rhythmcache.dioxamine.core

object Constants {
    const val DEVICE_TMP_DIR = "/data/local/tmp"
    const val SCRCPY_SERVER_VERSION = "5.0.1"

    // Each scrcpy server started by the app has its own scid (which names its socket) and its own
    // jar, so mirroring and the touchpad can run together and never stop each other.
    const val SCRCPY_LAUNCHER_JAR = "scrcpy-launcher.jar"
    const val SCRCPY_SCID_MIRROR = "10d10001"
    const val SCRCPY_SCID_TOUCHPAD = "10d10002"

    fun scrcpySocketName(scid: String): String = "scrcpy_$scid"

    /**
     * Shell command that starts scrcpy-server through ScrcpyLauncher (src_ext/DioxAgent.java).
     * The options travel in an environment variable because some Samsung encoders crash when the
     * process command line is longer than 255 characters. [scid] stays visible for pkill.
     */
    fun scrcpyServerCommand(scid: String, serverArgs: String): String {
        val options = "$SCRCPY_SERVER_VERSION scid=$scid $serverArgs"
        return "SCRCPY_ARGS='$options' " +
            "CLASSPATH=$DEVICE_TMP_DIR/scrcpy-server.jar:$DEVICE_TMP_DIR/$SCRCPY_LAUNCHER_JAR " +
            "app_process / ScrcpyLauncher scid=$scid"
    }

    /** Stops only the server started with [scid]. The brackets keep pkill from matching its own shell. */
    fun scrcpyKillCommand(scid: String): String = "pkill -f 'scid=${scid.dropLast(1)}[${scid.last()}]'"
}
