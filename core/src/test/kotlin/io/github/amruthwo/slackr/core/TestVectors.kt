// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

/**
 * Made by tweetnacl-js and the web client's link.js (tools/webtest/vectors.js, run with gjs), so phones and
 * browsers are held to the same bytes. Also listed in docs/SECURITY.md.
 */
object TestVectors {
    const val SECRETBOX = "5d958e7175b2d948be72b0eaaef97a800d93592cacb8"
    const val X25519_PUB_A = "07a37cbc142093c8b755dc1b10e86cb426374ad16aa853ed0bdfc0b2b86d1c7c"
    const val X25519_SHARED = "c9ea6a3f79a000b60b076d4afc990b272f3f0b5aaa3f0b8713c209273e363863"
    const val HMAC = "8cdb5d164256ee9da47e4f2b014bd4446f15edc4a821aa7a665d090ebe199c639c2d9c62d3f6c2ad5c157660e91dfdc2cf58d70a6be544e2c1ffcd90f97f1d72"
    const val HKDF = "e631c19071095d059c567382575a942a4f6e88255ba916fe69292877a023d8bef38567fc8bbf45a5bf030f914e27e7bdd7c1877df1b8bf8dabcc838a5ba4f556"
    const val HANDSHAKE = "{\"t\":\"hs\",\"v\":1,\"e\":\"B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9/AsrhtHHw=\",\"p\":null}\n{\"t\":\"hs\",\"v\":1,\"e\":\"VxR2nRFr92Q2rnS8eT0sMK0ZA8WaxSc4BcfiaYtBDDY=\",\"p\":\"+BfehU/Y5245Q46aVK1AZjaHBbkx5dtV88DyyL1W4lloEeLvbbB42AYAN6HJHlFXeCygSPX+S7xp+oFxk1yhNg==\"}\n{\"t\":\"hs\",\"v\":1,\"e\":null,\"p\":\"e0p3Un6T0S94lksCikkxbABb6kd1/t4UxJgrj+xjglTQoscm1+a2LMorUXByyj359j2taKq22UesGO/QXpFwcQ==\"}\nGRdq9vCWnWhh4AMjK8Z7PMMgRjzF4zX0aQ=="
    const val MEDIA_TOKEN = "-k1XFX94dH7D4ZpI1GHNhw"
    const val DM_KEY = "5cdc7075c94fc89383a535b715243c509789919295a4c1406d96b643eabc8baf"
    const val DM_NONCE = "yMfGxcTDwsHAv769vLu6ubi3trW0s7Kx"
    const val DM_BOX = "BknIFhIhTQc3hZLpt6EcV6iGqPT6I59/TWqM13NSV6u3cVqnI5F4YTR4t/Nz8VlAUFGm"
    const val DM_CODE = "0068 6945 3365"
}
