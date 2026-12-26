# What R8 must not take away.
#
# Everything here is a case where a name survives only because something looks it up at runtime,
# and R8 cannot see the lookup. The cost of getting one wrong is not a crash in a test: it is a
# vault that will not open, or a desktop link that hangs, on somebody's phone.

# ── kotlinx.serialization ───────────────────────────────────────────────────
#
# The compiler plugin writes a `$$serializer` object beside every @Serializable class and a
# `Companion.serializer()` that hands it out. Both are reached reflectively the first time a
# type is written or read, so neither is reachable as far as R8 is concerned. This is the
# library's own recommended block, narrowed to the packages that actually hold serialized types:
# the vault format, the item model and the desktop link's wire.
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

# A sealed hierarchy is serialized by its subclasses' names. Renaming one changes the bytes a
# vault is written with, which would make every older vault unreadable by a newer build — the
# quietest possible data loss.
-keep class com.passmanager.domain.item.ItemPayload { *; }
-keep class com.passmanager.domain.item.ItemPayload$* { *; }
-keep class com.passmanager.link.wire.LinkMsg { *; }
-keep class com.passmanager.link.wire.LinkMsg$* { *; }

# ── Named from the manifest ─────────────────────────────────────────────────
#
# The system instantiates these by name. AGP keeps what the merged manifest names
# already; this is here so that a rename in the source that forgets the manifest
# fails loudly at build time rather than at launch.
-keep class com.passmanager.app.MainActivity { *; }
-keep class com.passmanager.app.AutofillActivity { *; }
-keep class com.passmanager.app.PassManagerAutofillService { *; }
-keep class com.passmanager.data.ClipboardClearReceiver { *; }

# ── Kept for the stack traces that matter ───────────────────────────────────
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
