# TerraVita SDK

[English guide](EXTENSIONS.md) · [Руководство на русском](EXTENSIONS.ru.md) · [Settings / Настройки](CONFIG.md)

Unpack the entire ZIP and use JDK 21. Run the following command in the extracted SDK directory to build the Orchard Care add-on. The first run needs internet access for Gradle and NeoForge dependencies.

Распакуйте ZIP целиком. Из каталога SDK соберите пример Orchard Care с JDK 21. Для первой сборки понадобится интернет, чтобы скачать Gradle и зависимости NeoForge.

```sh
./gradlew -p examples/orchard-care build
```

Windows · `gradlew.bat -p examples/orchard-care build`

- `examples/orchard-care/build/libs/` contains the resulting add-on. Готовый аддон появится здесь.
- `repository/` contains the local Maven dependency, its sources and Javadoc. Здесь находится локальная зависимость Maven с исходниками API и документацией.
- `javadoc/index.html` opens the offline reference. Откройте этот файл в браузере для просмотра справочника.
- `samples/` contains the game-ready example add-on and datapack. Здесь лежат готовый пример аддона и датапак.

For gameplay install TerraVita 0.3.0 and Dynamic Waters 15 separately. Keep API artifacts out of the mods folder.

Для игры отдельно установите TerraVita 0.3.0 и Dynamic Waters 15. В папку mods кладётся полная версия TerraVita. API нужен при компиляции.
