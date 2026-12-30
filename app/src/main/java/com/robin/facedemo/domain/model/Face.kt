package com.robin.facedemo.domain.model

data class Face(
    val id: String,
    val name: String,
    val imagePath: String,
    val label: Int,
    val embedding: FloatArray? = null,
    val personId: Long = label.toLong(),
    val sampleId: Long = id.toLongOrNull() ?: 0L,
    val createdAt: Long = 0L,
    val qualityScore: Float? = null,
    val isCover: Boolean = false
) {
    val hasEmbedding: Boolean
        get() = embedding != null && embedding.isNotEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Face) return false
        return id == other.id &&
            name == other.name &&
            imagePath == other.imagePath &&
            label == other.label &&
            personId == other.personId &&
            sampleId == other.sampleId &&
            createdAt == other.createdAt &&
            qualityScore == other.qualityScore &&
            isCover == other.isCover &&
            (embedding contentEquals other.embedding)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + imagePath.hashCode()
        result = 31 * result + label
        result = 31 * result + personId.hashCode()
        result = 31 * result + sampleId.hashCode()
        result = 31 * result + createdAt.hashCode()
        result = 31 * result + (qualityScore?.hashCode() ?: 0)
        result = 31 * result + isCover.hashCode()
        result = 31 * result + (embedding?.contentHashCode() ?: 0)
        return result
    }
}
