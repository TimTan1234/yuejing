package com.yuejing.reader.core.database

import androidx.room.TypeConverter
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.RemoteProtocol
import com.yuejing.reader.core.model.SourceType

class DatabaseConverters {
    @TypeConverter
    fun sourceTypeToString(value: SourceType): String = value.name

    @TypeConverter
    fun stringToSourceType(value: String): SourceType = SourceType.valueOf(value)

    @TypeConverter
    fun readStatusToString(value: ReadStatus): String = value.name

    @TypeConverter
    fun stringToReadStatus(value: String): ReadStatus = ReadStatus.valueOf(value)

    @TypeConverter
    fun remoteProtocolToString(value: RemoteProtocol): String = value.name

    @TypeConverter
    fun stringToRemoteProtocol(value: String): RemoteProtocol = RemoteProtocol.valueOf(value)
}
