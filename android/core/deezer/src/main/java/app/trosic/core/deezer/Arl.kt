package app.trosic.core.deezer

/**
 * Pulls the ARL out of whatever the user actually pasted.
 *
 * Three shapes reach this field in practice, and only one of them is the bare token:
 *
 *  * the whole `Cookie` header, copied from the Network tab or a cookie editor's "copy all";
 *  * a single `arl=…` pair, which is what most cookie extensions put on the clipboard;
 *  * the value on its own.
 *
 * Taking only the third is not a missing convenience, it is a silent failure: the value goes
 * straight into `Cookie: arl=…`, so a pasted `arl=abc` becomes `Cookie: arl=arl=abc` and Deezer
 * answers as though the credential were wrong. The user is then told their brand-new ARL was
 * refused, which sends them to mint another one instead of pasting it differently.
 *
 * The three shapes, and the length-and-hex check below, are the ones Sonora uses
 * (`crates/music/src/deezer/auth.rs`); that app signs people in with this every day.
 */
fun arlFromInput(input: String): String? {
    val trimmed = input.trim()
    for (pair in trimmed.split(';')) {
        val index = pair.indexOf('=')
        if (index <= 0) continue
        if (pair.substring(0, index).trim().equals("arl", ignoreCase = true)) {
            val value = pair.substring(index + 1).trim()
            // Found the pair, so this is the answer either way: a malformed arl is worth
            // reporting as malformed rather than falling through and being called missing.
            return if (looksLikeArl(value)) value else null
        }
    }
    return if (looksLikeArl(trimmed)) trimmed else null
}

/**
 * An ARL is a hex token, around 192 characters in practice.
 *
 * The floor is 32 rather than 192 so a shorter token from some other Deezer client is still
 * tried; the point of the check is to catch a pasted cookie header or a truncated copy, not to
 * enforce a length Deezer has never promised.
 */
fun looksLikeArl(value: String): Boolean =
    value.length >= 32 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
