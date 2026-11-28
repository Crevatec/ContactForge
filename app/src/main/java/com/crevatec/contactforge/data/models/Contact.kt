package com.crevatec.contactforge.data.models

enum class ContactSource { GOOGLE, SIM, DEVICE, APP, OTHER }

data class Contact(
    val rawId: Long,
    val name: String,
    val phones: List<String>,
    val source: ContactSource,
    val accountName: String?,
    val accountType: String?
)
