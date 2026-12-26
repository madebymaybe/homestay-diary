# Default ProGuard rules for Homestay Diary.
# Keep Room generated implementations and WorkManager workers.
-keep class * extends androidx.room.RoomDatabase
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
