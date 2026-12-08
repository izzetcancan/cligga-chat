package com.cligga.cliggachat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.cligga.cliggachat.data.crypto.AccountData
import com.cligga.cliggachat.data.serializer.AccountDataSerializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class AccountRepository(private val context: Context) {
    private val dataStore: DataStore<AccountData> = DataStoreFactory.create(
        serializer = AccountDataSerializer,
        produceFile = { context.dataStoreFile("account.pb") }
    )

    suspend fun saveAccountData(accountData: AccountData) = withContext(Dispatchers.IO) {
        dataStore.updateData { _ -> accountData }
    }

    suspend fun loadAccountData(): AccountData = withContext(Dispatchers.IO) {
        return@withContext dataStore.data.first()
    }

    suspend fun hasAccount(): Boolean = withContext(Dispatchers.IO) {
        val ad = dataStore.data.first()
        return@withContext ad != AccountData.getDefaultInstance()
    }

    suspend fun deleteAccount() = withContext(Dispatchers.IO) {
        val empty = AccountData.getDefaultInstance()
        dataStore.updateData { empty }
    }
}