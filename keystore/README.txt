Demo signing materials (local only).
演示签名文件（仅本机使用，勿提交到 Git）。

1. Place geotag-demo.jks here (or generate your own).
2. Copy keystore.properties.example → keystore.properties and fill passwords.
3. Run: gradlew assembleRelease

生成的 APK 可放在 release/ 或上传到 GitHub Releases，供客户安装。
Do NOT commit *.jks or keystore.properties.
