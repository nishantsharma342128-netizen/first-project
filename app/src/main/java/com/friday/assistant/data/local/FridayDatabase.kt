package com.friday.assistant.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.friday.assistant.data.local.dao.AutomationDao
import com.friday.assistant.data.local.dao.ConversationDao
import com.friday.assistant.data.local.dao.MemoryDao
import com.friday.assistant.data.local.dao.ProjectDao
import com.friday.assistant.data.local.dao.TaskDao
import com.friday.assistant.data.local.entity.AutomationRuleEntity
import com.friday.assistant.data.local.entity.ConversationEntity
import com.friday.assistant.data.local.entity.MemoryEntity
import com.friday.assistant.data.local.entity.MessageEntity
import com.friday.assistant.data.local.entity.ProjectEntity
import com.friday.assistant.data.local.entity.TaskEntity
import com.friday.assistant.data.local.entity.TaskLogEntity

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        MemoryEntity::class,
        TaskEntity::class,
        TaskLogEntity::class,
        ProjectEntity::class,
        AutomationRuleEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class FridayDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun memoryDao(): MemoryDao
    abstract fun taskDao(): TaskDao
    abstract fun projectDao(): ProjectDao
    abstract fun automationDao(): AutomationDao

    companion object {
        @Volatile
        private var INSTANCE: FridayDatabase? = null

        fun getInstance(context: Context): FridayDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FridayDatabase::class.java,
                    "friday_os.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
