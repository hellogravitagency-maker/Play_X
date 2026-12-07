package com.playx.player.jam.crypto

/**
 * Safe facade over the UniFFI-generated `gx_crypto` Rust library.
 *
 * If the native `.so` fails to load on a device (e.g., unsupported ABI or corrupted install),
 * [isAvailable] returns `false` so GX Jam entry points stay hidden while GX Player works normally.
 */
object JamCrypto {
    val isAvailable: Boolean by lazy {
        runCatching {
            generateCodeSecret().length == 8
        }.getOrDefault(false)
    }

    fun newCodeSecret(): String = generateCodeSecret()

    fun parseCode(rawInput: String): NormalizedCode = normalizeCode(rawInput)

    fun formatJamCode(nameplate: String, secret: String): String = formatCode(nameplate, secret)

    fun startSpake2(nameplate: String, secret: String, role: JamRole): Spake2Session =
        Spake2Session(nameplate, secret, role)

    fun startNoiseKkInitiator(
        myXPriv: ByteArray,
        peerXPub: ByteArray,
        nameplate: String,
        role: JamRole
    ): NoiseKkSession = NoiseKkSession.newInitiator(myXPriv, peerXPub, nameplate, role)

    fun startNoiseKkResponder(
        myXPriv: ByteArray,
        peerXPub: ByteArray,
        nameplate: String,
        role: JamRole
    ): NoiseKkSession = NoiseKkSession.newResponder(myXPriv, peerXPub, nameplate, role)

    fun createIdentity(): IdentityKeypair = generateIdentity()

    fun sign(edPriv: ByteArray, message: ByteArray): ByteArray = signEd25519(edPriv, message)

    fun verify(edPub: ByteArray, message: ByteArray, signature: ByteArray): Boolean =
        verifyEd25519(edPub, message, signature)

    fun friendId(edPub: ByteArray): String = computeFriendId(edPub)

    fun mailboxId(edPub: ByteArray): String = computeMailboxId(edPub)

    fun safetyNumber(edPubA: ByteArray, edPubB: ByteArray): String = computeSafetyNumber(edPubA, edPubB)

    fun sealFriendInvite(
        inviterEdPriv: ByteArray,
        receiverXPub: ByteArray,
        payload: ByteArray
    ): ByteArray = sealInvite(inviterEdPriv, receiverXPub, payload)

    fun openFriendInvite(receiverXPriv: ByteArray, sealedBytes: ByteArray): OpenedInvite =
        openInvite(receiverXPriv, sealedBytes)

    fun newStreamCipher(role: JamRole, sharedSecret: ByteArray): JamSessionCrypto =
        createStreamCipher(role, sharedSecret)
}
