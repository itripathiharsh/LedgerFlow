# Keep Kotlinx Serialization generated serializers & Room entities
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { *** serializer(...); }
-keep,includedescriptorclasses class com.ledgerflow.app.**$$serializer { *; }
-keepclassmembers class com.ledgerflow.app.** { *** Companion; }
-keepclasseswithmembers class com.ledgerflow.app.** { kotlinx.serialization.KSerializer serializer(...); }

# Keep in-app updater receivers, FileProvider, and persisted state classes across R8 shrinking
-keep class com.ledgerflow.app.update.UpdateInstallStatusReceiver { *; }
-keep class com.ledgerflow.app.update.AppReplacedReceiver { *; }
-keep class com.ledgerflow.app.domain.UpdateManifest { *; }
-keep class com.ledgerflow.app.security.VaultSessionState { *; }
-keep class com.ledgerflow.app.data.sync.LedgerVaultBackup { *; }
-keep class com.ledgerflow.app.data.remote.Supabase** { *; }
-keep class androidx.core.content.FileProvider { *; }
-keep class androidx.activity.result.** { *; }
-keep class androidx.activity.compose.** { *; }

# PDF text is all that is read, so the optional JPEG 2000 image decoder is not shipped.
-dontwarn com.gemalto.jp2.JP2Decoder
