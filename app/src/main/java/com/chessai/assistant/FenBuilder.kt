package com.chessai.assistant

/** Combines a recognized piece placement with explicitly supplied game metadata. */
object FenBuilder {
    fun build(placement: String, metadata: String): String? {
        val fields = metadata.trim().split(Regex("\\s+"))
        if (fields.size != 5) return null
        val fen = "$placement ${fields.joinToString(" ")}"
        return fen.takeIf { FenMetadataValidator.validate(it).valid }
    }
}
