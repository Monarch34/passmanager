# Names that are looked up at runtime, where R8 cannot see it.
# kotlinx.serialization reaches the generated serializers by reflection.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keepclassmembers class com.passmanager.domain.**, com.passmanager.format.**, com.passmanager.link.** {
    *** Companion;
}
-keepclasseswithmembers class com.passmanager.domain.**, com.passmanager.format.**, com.passmanager.link.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.passmanager.domain.**$$serializer { *; }
-keep,includedescriptorclasses class com.passmanager.format.**$$serializer { *; }
-keep,includedescriptorclasses class com.passmanager.link.**$$serializer { *; }

# The types a vault and the link's messages are written as.
-keep class com.passmanager.domain.item.ItemPayload { *; }
-keep class com.passmanager.domain.item.ItemPayload$* { *; }
-keep class com.passmanager.link.wire.LinkMsg { *; }
-keep class com.passmanager.link.wire.LinkMsg$* { *; }

# Instantiated by name from the manifest.
-keep class com.passmanager.app.MainActivity { *; }
-keep class com.passmanager.app.AutofillActivity { *; }
-keep class com.passmanager.app.PassManagerAutofillService { *; }
-keep class com.passmanager.data.ClipboardClearReceiver { *; }

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
