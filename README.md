# VilágRadar

Magyar nyelvű, natív Android irányítópult a geopolitikai hírek követéséhez. Kotlin, Jetpack Compose és Material 3. Az alkalmazás első indításkor és kézi frissítéskor valódi adatokat kér le. Megnyitva 30 percenként frissít. A legutóbbi mérés, a trend, a felkészülési lista és a beállítások az eszközön maradnak.

## Futtatás

Nyisd meg a repót Android Studióban. A Gradle szinkronhoz JDK 17 vagy 21, Gradle 8.11.1, Android SDK 35 és Android Build Tools 35.0.0 szükséges. A fejlesztői APK parancssorból is előállítható a telepített Gradle-lel.

```sh
gradle :app:assembleDebug
```

Az APK az `app/build/outputs/apk/debug/app-debug.apk` útvonalon készül. A minimális Android-verzió 8.0 (API 26).

## Adatok

| Forrás | Az app viselkedése |
|---|---|
| [GDELT DOC 2.0](https://blog.gdeltproject.org/gdelt-doc-2-0-api-debuts/) | Két geopolitikai keresés, lekérdezésenként legfeljebb 25 találat az utolsó két napból. |
| Google Hírek RSS | Tizenkét régiós keresés, angol, magyar, spanyol, portugál és francia kiadásokban. A GDELT-tel összevont, duplikációmentes listából legfeljebb 45 címsor kerül a mérésbe, régiós keresésenként váltott sorrendben válogatva. A kiadás a keresés területi fókuszát jelzi. |
| [Polymarket Gamma](https://docs.polymarket.com/api-reference/search/search-markets-events-and-profiles) | Négy témakör keresése. A keresési válaszból a témába illő, nyitott, Igen/Nem piacok közül a legnagyobb forgalmú kerül a képernyőre, a tényleges piaci kérdéssel. |
| Yahoo Finance | BNO, GLD, ITA, FXE, valamint USA, Európa, Japán, Hongkong, India, Brazília, Dél-Afrika és Ausztrália piaci mutatói a nyilvános, változható chart-végpontról. Az app megjeleníti az árfolyam idejét. |

Az adatforrások kulcs nélkül kérhetők le. A szolgáltatások időnként hibát vagy üres találatot adhatnak. Az app jelzi a forráshibát, a rendelkezésre álló adatokat megmutatja, és megjelöli a korábbi mérést vagy árfolyamot, ha a friss lekérés sikertelen. Első sikeres hírlekérés előtt a mérők üres állapotban maradnak.

## A pontozás és a riasztások

A VilágRadar címsoralapú indexet jelenít meg. A natív verzió a nyilvános címsorok kulcsszó-egyezéseit számolja, és megmutatja a pontokhoz kapcsolódó címsorokat. Önállóan reprodukálható, átlátható modell, amelynek eredménye eltérhet a Muse AI-pontozásától. A piaci árak külön jelzések. A globális index nem kalibrált eseményvalószínűség.

- A globális pontszámban a nagyhatalmi, konfliktus-, katonai, gazdasági és invertált diplomáciai pillér súlya 30%, 25%, 25%, 10% és 10%.
- A személyes index 55% globális érték és 45% magyar kitettség. A kitettség külön is látható.
- A létra határai 15 / 30 / 45 / 60. A riasztási küszöböket a felhasználó módosíthatja. A natív induló beállítás a képernyőképek szerinti 25% és 50%.
- A napló egy mért felfelé történő átlépést rögzít. Ha egy méréssel mindkét határ átlépésre kerül, a magasabb riasztás jelenik meg. A csendes időszakban mért átlépést a napló megjelöli. A riasztás az alkalmazáson belül látható.
