package io.github.yulbax.erkin.data.rules

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

internal object RuleMigrations {
    val CONDITIONS_TABLE = object : Migration(49, 50) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `rule_conditions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `ruleId` INTEGER NOT NULL, " +
                    "`type` TEXT NOT NULL, `value` TEXT NOT NULL, " +
                    "FOREIGN KEY(`ruleId`) REFERENCES `routing_rules`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            connection.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_rule_conditions_ruleId_type_value` ON `rule_conditions` (`ruleId`, `type`, `value`)"
            )
            connection.execSQL("INSERT INTO rule_conditions (ruleId, type, value) SELECT id, type, value FROM routing_rules ORDER BY id")
            connection.execSQL("ALTER TABLE routing_rules DROP COLUMN type")
            connection.execSQL("ALTER TABLE routing_rules DROP COLUMN value")
        }
    }
}
