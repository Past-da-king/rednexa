package com.example.rednexa.data

import com.example.rednexa.model.Contact
import com.example.rednexa.storage.ContactDao
import com.example.rednexa.storage.ContactEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ContactRepository(private val contactDao: ContactDao) {

    suspend fun insertContact(contact: Contact) {
        contactDao.insertContact(contact.toContactEntity())
    }

    suspend fun updateContact(contact: Contact) {
        contactDao.updateContact(contact.toContactEntity())
    }

    suspend fun getContactById(userId: String): Contact? {
        return contactDao.getContactById(userId)?.toContact()
    }

    fun getAllContacts(): Flow<List<Contact>> {
        return contactDao.getAllContacts().map { entities ->
            entities.map { it.toContact() }
        }
    }

    suspend fun deleteContact(userId: String) {
        contactDao.deleteContact(userId)
    }

    suspend fun markContactAsTrusted(userId: String) {
        contactDao.markContactAsTrusted(userId)
    }

    suspend fun markContactAsUntrusted(userId: String) {
        contactDao.markContactAsUntrusted(userId)
    }
}

fun ContactEntity.toContact(): Contact {
    return Contact(
        userId = userId,
        username = username,
        publicKey = publicKey,
        signingPublicKey = signingPublicKey,
        lastSeen = lastSeen,
        isTrusted = isTrusted,
        profilePicture = profilePicture
    )
}

fun Contact.toContactEntity(): ContactEntity {
    return ContactEntity(
        userId = userId,
        username = username,
        publicKey = publicKey,
        signingPublicKey = signingPublicKey,
        lastSeen = lastSeen,
        isTrusted = isTrusted,
        profilePicture = profilePicture
    )
}