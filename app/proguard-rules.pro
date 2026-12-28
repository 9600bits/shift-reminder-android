# Room board JSON and portable backups must keep the v3.2.0 field names and types.
-keepattributes Signature,InnerClasses,EnclosingMethod
-keep class com.shiftreminder.app.Archive { *; }
-keep class com.shiftreminder.app.Board { *; }
-keep class com.shiftreminder.app.LocationRule { *; }
-keep class com.shiftreminder.app.Duty { *; }
-keep class com.shiftreminder.app.Bell { *; }
-keep class com.shiftreminder.app.Change { *; }
-keep class com.shiftreminder.app.Leg { *; }
-keep class com.shiftreminder.app.Trade { *; }
-keep class com.shiftreminder.app.PayRates { *; }
-keep class com.shiftreminder.app.Attendance { *; }
-keep class com.shiftreminder.app.Workplace { *; }
-keepattributes *Annotation*
-keep class com.shiftreminder.app.WorkplaceAdapter { *; }
-keep class com.shiftreminder.app.RulePlaceAdapter { *; }
-keep class com.shiftreminder.app.Deal { *; }

# Room looks up the generated database implementation by name.
-keep class com.shiftreminder.app.ScheduleDatabase { *; }
-keep class com.shiftreminder.app.ScheduleDatabase_Impl { *; }
