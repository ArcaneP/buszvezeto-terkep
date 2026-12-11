Buszvezetői térkép – Android projekt

1. Hozz létre egy üres GitHub tárat (repository).
2. Töltsd fel ide az egész mappa tartalmát, a rejtett .github mappával együtt.
3. GitHub -> Actions -> "APK építése" -> Run workflow (vagy az első feltöltés után magától elindul).
4. Kb. 3-5 perc múlva a lefutott build alján, az Artifacts alatt töltsd le: buszvezeto-terkep-apk.
   Kicsomagolva app-debug.apk lesz: másold a telefonra és telepítsd (engedélyezni kell az ismeretlen forrásból telepítést).

A program a app/src/main/assets/index.html fájl; ha módosul az alkalmazás, csak ezt kell cserélni.
