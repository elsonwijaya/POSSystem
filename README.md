# POSSystem

A point-of-sale app for a small dessert shop. It rings up sales, takes cash or e-payment, prints receipts on a 58 mm thermal printer and keeps the sales history. It runs on one Windows PC, stores everything locally and needs no internet connection or account.

Built with Java 17, JavaFX and SQLite.

![New sale screen with product tiles and a cart](docs/screenshots/new-sale.png)

## Features

- **Sales:** tap products to fill the cart, or add several at once by type, variant and quantity.
- **Automatic discount:** 5% off from Rp 300.000 and 10% off from Rp 500.000.
- **Payment:** cash, with quick amounts and the change worked out for you, or e-payment. The app only records an e-payment. It doesn't connect to a payment provider.
- **Receipts:** printed on an ESC/POS thermal printer, with a PDF copy saved every time. Past receipts can be reprinted.
- **Order history:** filter by date, see the sales total, and check which products sell best.
- **Voids:** a wrong order is voided with a reason, never deleted. It stays in the history but no longer counts in sales.
- **Products:** add, edit and remove items. Past sales keep the name and price they were sold at.

| Payment | Receipt |
| --- | --- |
| ![Payment dialog showing the change due](docs/screenshots/payment.png) | ![Receipt for a completed sale](docs/screenshots/receipt.png) |

| Home | Order history |
| --- | --- |
| ![Home screen](docs/screenshots/home.png) | ![Order history with one voided order](docs/screenshots/order-history.png) |

*Screenshots use made-up products and sales.*

## Install (Windows)

1. Download `POSSystem-<version>.exe` from the [latest release](https://github.com/elsonwijaya/POSSystem/releases/latest).
2. Run it. You don't need Java or admin rights. The installer isn't code-signed, so Windows may show a warning first.
3. Open **POSSystem** from the Start menu or desktop shortcut.
4. Use **Add product** to put your first items on the menu.
5. In **Settings**, choose the receipt printer. Without a choice, receipts go to the Windows default printer.

To update, run the newer installer. It replaces the old version and keeps your data.

## Your data

Everything is in `%APPDATA%\POSSystem` (paste that into the File Explorer address bar):

| Path | Contents |
| --- | --- |
| `app_database.db` | Products, orders and settings |
| `Receipt History\` | PDF copies of receipts |
| `logs\` | Log files; `pos-0.log` is the newest |

**There is no automatic backup.** Close the app and copy `app_database.db` somewhere safe regularly, and always before updating.

## Using it for another shop

Some details are fixed in the code, so changing them means editing the source and building again:

| What | Where |
| --- | --- |
| Shop name, slogan and Instagram | `src/main/java/javafx/model/Receipt.java` |
| Shop name on the home screen | `src/main/resources/javafx/HomePage.fxml` |
| Closing lines on the receipt | `src/main/java/javafx/utils/ThermalPrinter.java` |
| Product types (Cube Cake, Tart, Pudding) | `src/main/java/javafx/model/ProductType.java` |
| Discount levels | `src/main/java/javafx/model/Order.java` |

Prices are in whole Indonesian rupiah.

## Development

You need JDK 17. The Gradle wrapper (7.4.2) doesn't run on JDK 21. In PowerShell:

```powershell
git clone https://github.com/elsonwijaya/POSSystem.git
cd POSSystem

# Use a separate data folder, so test sales don't end up in the real database
$env:APPDATA = "$PWD\build\dev-data"

.\gradlew.bat run    # start the app
.\gradlew.bat test   # run the tests
```

To build the installer, install [WiX Toolset 3.14](https://github.com/wixtoolset/wix3/releases) and put it on your `PATH`, then run `.\gradlew.bat jpackage`. The `.exe` is written to `build\installers`.

Windows is the only platform that is built and released. `build.gradle` also has Linux and macOS packaging settings, but they are untested.

### Code layout

| Path | Contents |
| --- | --- |
| `src/main/java/javafx/controller` | One controller per screen |
| `src/main/java/javafx/model` | Products, orders, payments and receipts |
| `src/main/java/javafx/utils` | Rupiah parsing, printing, logging and theme |
| `src/main/java/database` | SQLite access and schema migrations |
| `src/main/resources` | FXML screens and CSS |
| `src/test/java` | JUnit tests |

### Releasing

1. Set `appVersion` in `gradle.properties` and merge it to `master`.
2. Create a release with the tag `v<appVersion>`, for example `v1.5.0`. The build fails if the two don't match.
3. GitHub Actions runs the tests, builds the installer and attaches it to the release.
