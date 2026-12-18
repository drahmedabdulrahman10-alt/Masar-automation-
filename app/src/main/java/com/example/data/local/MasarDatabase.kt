package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        FlowEntity::class,
        VariableEntity::class,
        ExecutionLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class MasarDatabase : RoomDatabase() {

    abstract fun flowDao(): FlowDao
    abstract fun variableDao(): VariableDao
    abstract fun executionLogDao(): ExecutionLogDao

    companion object {
        private const val DATABASE_NAME = "masar_automation.db"

        @Volatile
        private var instance: MasarDatabase? = null

        fun getInstance(context: Context): MasarDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MasarDatabase::class.java,
                    DATABASE_NAME
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
