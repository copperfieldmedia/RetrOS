package org.retros.console.frontend

import android.text.Html

private val descriptionEntity = Regex("&(?:#[xX][0-9a-fA-F]+|#[0-9]+|[A-Za-z][A-Za-z0-9]*);")

/** Decode provider entities once, without parsing the description's plain text as HTML. */
internal fun decodeDescriptionEntities(description: String): String = descriptionEntity.replace(description) { match ->
    val entity = match.value
    if (entity.startsWith("&#")) {
        val hexadecimal = entity[2].equals('x', ignoreCase = true)
        val codePoint = entity.substring(if (hexadecimal) 3 else 2, entity.lastIndex)
            .toIntOrNull(if (hexadecimal) 16 else 10)
        if (codePoint == null || codePoint == 0 || !Character.isValidCodePoint(codePoint) || codePoint in 0xD800..0xDFFF) {
            entity
        } else {
            String(Character.toChars(codePoint))
        }
    } else {
        Html.fromHtml(entity, Html.FROM_HTML_MODE_LEGACY).toString()
    }
}
