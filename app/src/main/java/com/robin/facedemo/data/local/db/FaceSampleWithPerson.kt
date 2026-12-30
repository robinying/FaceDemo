package com.robin.facedemo.data.local.db

import androidx.room.ColumnInfo

data class FaceSampleWithPerson(
    @ColumnInfo(name = "sample_id")
    val sampleId: Long,
    @ColumnInfo(name = "person_id")
    val personId: Long,
    @ColumnInfo(name = "person_name")
    val personName: String,
    @ColumnInfo(name = "image_path")
    val imagePath: String,
    @ColumnInfo(name = "embedding", typeAffinity = ColumnInfo.BLOB)
    val embedding: ByteArray?,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "cover_sample_id")
    val coverSampleId: Long? = null,
    @ColumnInfo(name = "quality_score")
    val qualityScore: Float? = null
)
