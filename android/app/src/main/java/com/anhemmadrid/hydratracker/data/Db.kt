package com.anhemmadrid.hydratracker.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import com.anhemmadrid.hydratracker.Kind
import kotlinx.coroutines.flow.Flow

/** One logged drink/supplement. `cup` keeps the cup size at log time; `day` is the local yyyy-MM-dd. */
@Entity(tableName = "entries")
data class Entry(
    @PrimaryKey val id: String,
    val kind: Kind,
    val cups: Int,
    val cup: Int,
    val atMillis: Long,
    val day: String,
)

@Dao
interface EntryDao {
    @Query("SELECT * FROM entries ORDER BY atMillis DESC")
    fun observeAll(): Flow<List<Entry>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: Entry)

    @Update
    suspend fun update(entry: Entry)

    @Delete
    suspend fun delete(entry: Entry)
}

class Converters {
    @TypeConverter fun fromKind(kind: Kind): String = kind.name
    @TypeConverter fun toKind(value: String): Kind = Kind.valueOf(value)
}

@Database(entities = [Entry::class], version = 1, exportSchema = false)
@TypeConverters(Converters::class)
abstract class HydraDb : RoomDatabase() {
    abstract fun entries(): EntryDao

    companion object {
        @Volatile private var instance: HydraDb? = null
        fun get(context: Context): HydraDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, HydraDb::class.java, "hydra.db").build().also { instance = it }
        }
    }
}
