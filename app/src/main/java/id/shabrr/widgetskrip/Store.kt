package id.shabrr.widgetskrip

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "widgets")
data class WidgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val size: String,
    val script: String,
    val stateJson: String = "{}",
    val cacheJson: String = "{}",
    val secretsJson: String = "[]", // [{name,host}] tanpa nilai
    val approvedSecretsJson: String = "[]",
    val domainsJson: String = "[]",
    val refreshMinutes: Int = 60,
    val lastRefresh: Long = 0,
    val lastError: String? = null,
    val lastDate: String = "",
)

@Dao
interface WidgetDao {
    @Query("SELECT * FROM widgets ORDER BY id DESC") fun all(): Flow<List<WidgetEntity>>
    @Query("SELECT * FROM widgets WHERE id=:id") suspend fun byId(id: Long): WidgetEntity?
    @Query("SELECT * FROM widgets") suspend fun allNow(): List<WidgetEntity>
    @Insert suspend fun insert(w: WidgetEntity): Long
    @Update suspend fun update(w: WidgetEntity)
    @Delete suspend fun delete(w: WidgetEntity)
}

@Database(entities = [WidgetEntity::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() { abstract fun dao(): WidgetDao }

object Db {
    @Volatile private var db: AppDb? = null
    fun get(ctx: Context): AppDb = db ?: synchronized(this) {
        db ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "widget-skrip.db")
            .fallbackToDestructiveMigration().build().also { db = it }
    }
}

/** Peta appWidgetId -> widgetId pustaka, di SharedPreferences sederhana. */
object Bindings {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("bindings", Context.MODE_PRIVATE)
    fun set(ctx: Context, appWidgetId: Int, widgetId: Long) =
        prefs(ctx).edit().putLong("w$appWidgetId", widgetId).apply()
    fun get(ctx: Context, appWidgetId: Int): Long = prefs(ctx).getLong("w$appWidgetId", -1)
    fun remove(ctx: Context, appWidgetId: Int) = prefs(ctx).edit().remove("w$appWidgetId").apply()
    fun installed(ctx: Context): Set<Long> =
        prefs(ctx).all.values.filterIsInstance<Long>().toSet()
}
