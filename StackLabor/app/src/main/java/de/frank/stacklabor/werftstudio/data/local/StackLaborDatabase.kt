package de.frank.stacklabor.werftstudio.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import de.frank.stacklabor.werftstudio.data.local.dao.BestandDao
import de.frank.stacklabor.werftstudio.data.local.dao.BewertungDao
import de.frank.stacklabor.werftstudio.data.local.dao.KatalogDao
import de.frank.stacklabor.werftstudio.data.local.dao.StackDao
import de.frank.stacklabor.werftstudio.data.local.dao.ZielDao
import de.frank.stacklabor.werftstudio.data.local.entity.AlternationsPartnerEntity
import de.frank.stacklabor.werftstudio.data.local.entity.BewertungEntity
import de.frank.stacklabor.werftstudio.data.local.entity.BewertungszelleEntity
import de.frank.stacklabor.werftstudio.data.local.entity.EigeneFrageEntity
import de.frank.stacklabor.werftstudio.data.local.entity.FrageAntwortEntity
import de.frank.stacklabor.werftstudio.data.local.entity.KonkurrenzEntity
import de.frank.stacklabor.werftstudio.data.local.entity.MittelEntity
import de.frank.stacklabor.werftstudio.data.local.entity.StackEintragDosisEntity
import de.frank.stacklabor.werftstudio.data.local.entity.StackEintragEntity
import de.frank.stacklabor.werftstudio.data.local.entity.StackEntity
import de.frank.stacklabor.werftstudio.data.local.entity.StackSortieransichtEntity
import de.frank.stacklabor.werftstudio.data.local.entity.StackZielEntity
import de.frank.stacklabor.werftstudio.data.local.entity.WirkstoffkomponenteEntity
import de.frank.stacklabor.werftstudio.data.local.entity.ZielEntity
import de.frank.stacklabor.werftstudio.data.tageslog.TagesHakenEntity
import de.frank.stacklabor.werftstudio.data.tageslog.TagesLogDao
import de.frank.stacklabor.werftstudio.data.tageslog.TagesPlanEntity

@Database(
    entities = [
        MittelEntity::class,
        WirkstoffkomponenteEntity::class,
        StackEntity::class,
        StackEintragEntity::class,
        StackEintragDosisEntity::class,
        AlternationsPartnerEntity::class,
        ZielEntity::class,
        StackZielEntity::class,
        EigeneFrageEntity::class,
        BewertungEntity::class,
        BewertungszelleEntity::class,
        KonkurrenzEntity::class,
        FrageAntwortEntity::class,
        StackSortieransichtEntity::class,
        TagesPlanEntity::class,
        TagesHakenEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
@TypeConverters(RoomConverters::class)
abstract class StackLaborDatabase : RoomDatabase() {
    abstract fun katalogDao(): KatalogDao
    abstract fun stackDao(): StackDao
    abstract fun zielDao(): ZielDao
    abstract fun bewertungDao(): BewertungDao
    abstract fun bestandDao(): BestandDao
    abstract fun tagesLogDao(): TagesLogDao

    companion object {
        const val DATEINAME: String = "stacklabor.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE stack_sortieransicht ADD COLUMN manuelleReihenfolge INTEGER NOT NULL DEFAULT 0",
                )
                // Vorhandene Einnahmereihenfolgen stammen aus der bisherigen Drag-and-Drop-Funktion.
                database.execSQL("UPDATE stack_sortieransicht SET manuelleReihenfolge = 1")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE stack_eintrag_dosis ADD COLUMN einheitText TEXT")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE mittel ADD COLUMN darreichungsformText TEXT")
                database.execSQL("ALTER TABLE stack_eintrag ADD COLUMN frequenzText TEXT")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE mittel ADD COLUMN loeslichkeitKiErmittelt INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE stack ADD COLUMN gesperrt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Einnahme-Protokoll: Planstände und Haken je Tag. */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `tageslog_plan` (`datum` TEXT NOT NULL, `inhalt` TEXT NOT NULL, PRIMARY KEY(`datum`))")
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tageslog_haken` (`datum` TEXT NOT NULL, `stackId` TEXT NOT NULL, `mittelId` TEXT NOT NULL, " +
                        "`variante` INTEGER NOT NULL, `angehaktUm` INTEGER NOT NULL, `inhalt` TEXT NOT NULL, PRIMARY KEY(`datum`, `stackId`, `mittelId`))",
                )
            }
        }

        @Volatile
        private var instance: StackLaborDatabase? = null

        fun getInstance(context: Context): StackLaborDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                StackLaborDatabase::class.java,
                DATEINAME,
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7).build().also { instance = it }
        }
    }
}
