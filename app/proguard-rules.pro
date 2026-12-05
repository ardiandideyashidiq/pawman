# Keep Navigation 3 @Serializable route keys and JSON kernel feed models
-keepattributes *Annotation*, InnerClasses
-keep class com.rdndds.pawman.PawmanTab { *; }
-keep class com.rdndds.pawman.feature.flasher.KernelFeedRoot { *; }
-keep class com.rdndds.pawman.feature.flasher.KernelFeedEntry { *; }

# Keep WorkManager / Room generated database implementations
-keep class * extends androidx.room.RoomDatabase { public <init>(); }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }

# Keep libsu RootService & AIDL binder
-keep class com.rdndds.pawman.core.root.PawmanRootService { *; }
-keep class com.rdndds.pawman.core.root.IRootFsService** { *; }
