RustCraft (Fabric 1.20.1) - Сборка в .jar

1. Скачай официальный шаблон Fabric Example Mod для 1.20.1 (https://fabricmc.net/develop/template) — из него нужны только папка gradle/, gradlew и gradlew.bat.
2. Скопируй gradlew, gradlew.bat и папку gradle/ в корень этого распакованного проекта.
3. Открой папку в IntelliJ IDEA (или терминале) и запусти:
   - Windows: gradlew.bat build
   - Linux/macOS: ./gradlew build
4. Готовый мод появится в build/libs/rustcraft-1.0.0.jar.
5. Закинь rustcraft-1.0.0.jar и fabric-api для 1.20.1 в папку mods/ на Aternos и в свой лаунчер.
