# Regole R8 aggiuntive: le librerie AndroidX portano già le proprie.

# ML Kit crea queste classi per nome: senza il costruttore il riconoscimento della scrittura non parte.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
# R8 può togliere il superfluo ma non riscrivere il resto: una classe di ML Kit controlla un campo final
# prima che sia assegnato, e con le ottimizzazioni l'app si chiudeva.
-keep,allowshrinking,allowobfuscation class com.google.mlkit.** { *; }
-keep,allowshrinking,allowobfuscation class com.google.android.gms.internal.mlkit_** { *; }
