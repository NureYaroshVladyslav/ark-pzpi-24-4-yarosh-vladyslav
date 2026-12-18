# Результати тестування Lab5

| Перевірка | Результат |
|---|---|
| Backend pytest | 226 passed, 1 warning |
| Тривалість pytest | 88,44 с |
| IoT HX711 | 342 перевірки успішно |
| Android unit-тести | Успішно |
| Android APK build | Успішно |
| Відновлення бази даних | 11/11 таблиць PASS |
| Збереження даних Docker Volume | Успішно |

Відеодемонстрація: https://youtu.be/4aUD5a7eI94

---

## Попередні результати

# Результати фінального тестування SmartNutrition

Дата: 13.12.2026

## Автоматизоване тестування чистих копій

| Компонент | Перевірка | Результат |
|---|---|---|
| Backend | SQLite | 218 passed, 1 skipped |
| Backend | PostgreSQL | 219 passed |
| Web | Автоматизовані тести | 76 passed |
| Web | TypeScript | Passed |
| Web | Production build | Passed |
| Web | npm audit | 0 vulnerabilities |
| Android | Unit-тести | Passed |
| Android | Debug APK | BUILD SUCCESSFUL |
| IoT | Компіляція ESP32-C3 | Passed |
| IoT | HX711 WASM | 342 assertions passed |

## Середовище IoT

- Arduino CLI: 1.6.0
- ESP32 Core: 4.0.0
- Adafruit BusIO: 1.17.4
- Adafruit GFX Library: 2.0.1
- Adafruit SSD1306: 2.5.18
- HX711 Arduino Library: 0.7.5
- FQBN: esp32:esp32:esp32c3:PartitionScheme=huge_app

## Використання пам'яті ESP32-C3

- Flash: 1549987 / 3145728 bytes (49%)
- Global variables: 44300 / 327680 bytes (13%)

## Ручне тестування

- Авторизація та ізоляція облікових записів.
- Синхронізація даних Web та Android.
- Каталог продуктів, щоденник, рецепти.
- ШІ-Порадник та згода на передавання даних.
- Обробка тимчасової недоступності Gemini.
- Автономний режим Android та синхронізація.
- Симуляція зважування та архів вимірювань.
- Очищення тестових даних двох QA-акаунтів.

## Безпека

Виконано попереднє сканування вихідного коду.
Три відомі секретні значення Backend не виявлено
у перевірених текстових файлах фінальної копії.

## Обмеження

- Фізичні ваги ESP32 не тестувалися.
- Модель HX711 є експериментальною симуляцією.
- Production-розгортання не перевірялося.
- Повний аудит безпеки не проводився.
- Наявні попередження Starlette, Kotlin та Gradle
  не призвели до падіння тестів або збірки.
- Повний аудит ліцензій залежностей WASM
  не завершено.
