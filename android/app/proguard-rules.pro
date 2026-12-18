# Keep names: enum names and class names are stored in preferences and the database,
# and readable stack traces matter more than the few hundred KB obfuscation would save.
-dontobfuscate

# Book source scripts reach these libraries through Rhino reflection.
# The desktop debugger in rhino.tools needs Swing and is never used.
-keep class !org.mozilla.javascript.tools.**, org.mozilla.javascript.** { *; }
-keep class org.jsoup.** { *; }
-keep class org.seimicrawler.xpath.** { *; }
-keep class com.jayway.jsonpath.** { *; }
-keep class net.minidev.** { *; }

# TDLib's native code looks up these classes and fields by name.
-keep class org.drinkless.tdlib.** { *; }

-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn org.jspecify.annotations.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn javax.lang.model.**
-dontwarn org.slf4j.**
-dontwarn org.json.**
-dontwarn com.google.gson.**
-dontwarn org.apache.**
-dontwarn jakarta.**
-dontwarn org.codehaus.**
-dontwarn com.fasterxml.**
-dontwarn org.antlr.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
