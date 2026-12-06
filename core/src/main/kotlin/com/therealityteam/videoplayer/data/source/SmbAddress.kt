package com.therealityteam.videoplayer.data.source

import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.session.Session

/**
 * Connect to an SMB server named as `nas` or `nas:4445` — a port other than 445, which a NAS
 * behind a tunnel or a Samba in a container may listen on. An address with more than one colon
 * (IPv6) is taken whole, on the standard port.
 */
fun SMBClient.connectTo(address: String): Connection {
    val port = address.substringAfterLast(':', "").toIntOrNull()
        ?.takeIf { address.count { it == ':' } == 1 && it in 1..65535 }
    return if (port != null) connect(address.substringBeforeLast(':'), port) else connect(address)
}

/** Some servers accept a guest handshake without issuing the key SMBJ needs for the session. */
fun Connection.openSmbSession(auth: AuthenticationContext): Session {
    try {
        return authenticate(auth)
    } catch (failure: RuntimeException) {
        if (!isMissingSmbSessionKey(failure)) throw failure
        if (!auth.isAnonymous) throw SourceException(SourceFault.AUTH, "SMB session requires an authenticated account", failure)
    }
    // A NAS may allow the standard Guest account while returning no usable key for null sessions.
    // Leave the negotiated dialect, signing and encryption settings intact.
    return try {
        authenticate(AuthenticationContext.guest())
    } catch (failure: RuntimeException) {
        if (!isMissingSmbSessionKey(failure)) throw failure
        throw SourceException(SourceFault.AUTH, "SMB session requires an authenticated account", failure)
    }
}

internal fun isMissingSmbSessionKey(failure: Throwable): Boolean =
    generateSequence(failure) { it.cause }.any { cause ->
        cause is NullPointerException && cause.stackTrace.any { frame ->
            frame.className == "com.hierynomus.smbj.connection.SMBSessionBuilder" ||
                frame.className == "com.hierynomus.smbj.connection.PacketSignatory"
        } && (cause.message?.contains("getEncoded") == true ||
            cause.stackTrace.firstOrNull()?.let { it.className == "com.hierynomus.smbj.connection.SMBSessionBuilder" &&
                it.methodName in setOf("deriveKey", "setupSession") } == true)
    }
