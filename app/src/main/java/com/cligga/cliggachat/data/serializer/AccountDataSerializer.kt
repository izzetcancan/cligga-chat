package com.cligga.cliggachat.data.serializer

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.cligga.cliggachat.data.crypto.AccountData
import com.google.protobuf.InvalidProtocolBufferException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

object AccountDataSerializer: Serializer<AccountData> {
     override val defaultValue: AccountData = AccountData.getDefaultInstance()

    override suspend fun readFrom(input: InputStream): AccountData = withContext(Dispatchers.IO) {
        try {
            return@withContext AccountData.parseFrom(input)
        } catch (e: InvalidProtocolBufferException) {
            throw CorruptionException("Cannot read proto.", e)
        }
    }

    override suspend fun writeTo(t: AccountData, output: OutputStream) =
        withContext(Dispatchers.IO) {
            t.writeTo(output)
        }
}