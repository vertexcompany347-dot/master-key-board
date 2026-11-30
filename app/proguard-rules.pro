-keep class com.smartkey.keyboard.data.db.** { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public <init>();
}
