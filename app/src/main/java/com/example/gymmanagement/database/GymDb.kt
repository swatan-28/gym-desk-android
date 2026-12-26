package com.example.gymmanagement.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class GymDb(context: Context, filename: String = "GymDesk.db") : SQLiteOpenHelper(context, filename, null, 3) {
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        val pk = "id INTEGER PRIMARY KEY AUTOINCREMENT"
        val owner = "owner INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE"
        val scoped = "UNIQUE(owner,id)"
        fun fk(column: String, table: String) = "FOREIGN KEY(owner,$column) REFERENCES $table(owner,id) ON DELETE CASCADE"
        fun table(name: String, columns: String) = db.execSQL("CREATE TABLE $name ($pk,$columns)")
        table("users", "name TEXT NOT NULL,email TEXT NOT NULL COLLATE NOCASE UNIQUE,phone TEXT NOT NULL,password TEXT NOT NULL,gym TEXT NOT NULL DEFAULT 'My Gym',address TEXT NOT NULL DEFAULT '',gym_phone TEXT NOT NULL DEFAULT '',currency TEXT NOT NULL DEFAULT 'INR',logo TEXT NOT NULL DEFAULT '',dark INTEGER NOT NULL DEFAULT 0, reminders INTEGER NOT NULL DEFAULT 0")
        table("members", "$owner,name TEXT NOT NULL CHECK(length(trim(name))>0),phone TEXT NOT NULL,email TEXT NOT NULL,gender TEXT NOT NULL,birth TEXT NOT NULL,emergency TEXT NOT NULL,address TEXT NOT NULL,joined TEXT NOT NULL,photo TEXT NOT NULL,archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN(0,1)),UNIQUE(owner,phone),$scoped")
        table("membership_plans", "$owner,name TEXT NOT NULL COLLATE NOCASE,months INTEGER NOT NULL CHECK(months BETWEEN 1 AND 120),price INTEGER NOT NULL CHECK(price BETWEEN 0 AND 99999999999),description TEXT NOT NULL,enabled INTEGER NOT NULL CHECK(enabled IN(0,1)),UNIQUE(owner,name),$scoped")
        table("memberships", "$owner,member_id INTEGER NOT NULL,plan_id INTEGER NOT NULL,plan_name TEXT NOT NULL,start TEXT NOT NULL,end TEXT NOT NULL CHECK(end>=start),fee INTEGER NOT NULL CHECK(fee BETWEEN 0 AND 99999999999),${fk("member_id","members")},${fk("plan_id","membership_plans")},$scoped,UNIQUE(owner,id,member_id)")
        table("attendance", "$owner,member_id INTEGER NOT NULL,day TEXT NOT NULL,in_at INTEGER NOT NULL CHECK(in_at>0),out_at INTEGER CHECK(out_at>=in_at),${fk("member_id","members")}")
        db.execSQL("CREATE UNIQUE INDEX one_open_visit ON attendance(member_id) WHERE out_at IS NULL")
        table("payments", "$owner,member_id INTEGER NOT NULL,membership_id INTEGER NOT NULL,amount INTEGER NOT NULL CHECK(amount BETWEEN 1 AND 99999999999),remaining INTEGER NOT NULL CHECK(remaining BETWEEN 0 AND 99999999999),method TEXT NOT NULL CHECK(method IN('Cash','UPI','Bank Transfer','Other')),day TEXT NOT NULL,paid_at INTEGER NOT NULL,currency TEXT NOT NULL,gym_name TEXT NOT NULL,member_name TEXT NOT NULL,${fk("member_id","members")},FOREIGN KEY(owner,membership_id,member_id) REFERENCES memberships(owner,id,member_id) ON DELETE CASCADE")
        table("expenses", "$owner,day TEXT NOT NULL,amount INTEGER NOT NULL CHECK(amount BETWEEN 1 AND 99999999999),category TEXT NOT NULL,description TEXT NOT NULL")
        table("trainers", "$owner,name TEXT NOT NULL,phone TEXT NOT NULL,email TEXT NOT NULL,specialty TEXT NOT NULL,joined TEXT NOT NULL,salary INTEGER CHECK(salary BETWEEN 0 AND 99999999999),availability TEXT NOT NULL,$scoped")
        table("trainer_assignments", "$owner,trainer_id INTEGER NOT NULL,member_id INTEGER NOT NULL,UNIQUE(owner,trainer_id,member_id),${fk("trainer_id","trainers")},${fk("member_id","members")}")
        table("equipment", "$owner,name TEXT NOT NULL,category TEXT NOT NULL,quantity INTEGER NOT NULL CHECK(quantity>0),purchased TEXT NOT NULL,cost INTEGER NOT NULL CHECK(cost BETWEEN 0 AND 99999999999),condition TEXT NOT NULL,last_service TEXT NOT NULL,next_service TEXT NOT NULL,notes TEXT NOT NULL,$scoped")
        table("equipment_maintenance", "$owner,equipment_id INTEGER NOT NULL,day TEXT NOT NULL,state TEXT NOT NULL,notes TEXT NOT NULL,${fk("equipment_id","equipment")}")
        table("activity_log", "$owner,title TEXT NOT NULL,detail TEXT NOT NULL,at INTEGER NOT NULL")
        table("notification_log", "$owner,tag TEXT NOT NULL,UNIQUE(owner,tag)")
        db.execSQL("CREATE INDEX memberships_member_dates ON memberships(owner,member_id,start,end)")
        db.execSQL("CREATE INDEX attendance_day ON attendance(owner,day,member_id)")
        db.execSQL("CREATE INDEX payments_membership ON payments(owner,membership_id)")
        db.execSQL("CREATE INDEX payments_day ON payments(owner,day)")
        db.execSQL("CREATE INDEX expenses_day ON expenses(owner,day)")
        onUpgrade(db, 1, 3)
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2 && newVersion >= 2) {
            db.execSQL("CREATE INDEX activity_recent ON activity_log(owner,at DESC)")
            db.execSQL("CREATE INDEX maintenance_due ON equipment(owner,next_service)")
        }
        if (oldVersion < 3 && newVersion >= 3) {
            db.execSQL("ALTER TABLE payments ADD COLUMN receipt TEXT NOT NULL DEFAULT ''")
            db.execSQL("UPDATE payments SET receipt='GD-' || printf('%08d',id) WHERE receipt=''")
            db.execSQL("CREATE UNIQUE INDEX receipt_number ON payments(owner,receipt)")
        }
    }
}
