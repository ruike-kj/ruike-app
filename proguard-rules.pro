# Manifest 里声明的入口类不能改名
-keep class top.ruikekj.app.MainActivity { *; }
-keep class top.ruikekj.app.BlogCheckJobService { *; }
-keep class top.ruikekj.app.BlogWidget { *; }
-keep class top.ruikekj.app.BlogActivity { *; }
-dontwarn **
