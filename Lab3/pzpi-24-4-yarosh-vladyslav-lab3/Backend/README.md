# SmartNutrition Backend

Серверна частина програмної системи SmartNutrition.

Лабораторна робота №3 з дисципліни «Аналіз та рефакторинг коду».

Виконав: Ярош Владислав, ПЗПІ-24-4.

## Використані технології

- Python 3.12
- FastAPI
- PostgreSQL
- SQLAlchemy ORM
- Psycopg 3
- Pydantic
- JWT
- Pytest

## Бізнес-логіка

- Обробка даних каталогу продуктів.
- Розрахунок харчової цінності продуктів і рецептів.
- Формування статистики за вибраний період.
- Обробка вимірювань IoT-компонента.
- Автентифікація та розмежування доступу користувачів.
- Експорт даних у форматах CSV та JSON.
- Взаємодія з вебзастосунком і мобільним застосунком Android.

## Адміністрування

Для адміністрування серверної частини створено окремий модуль `app/admin.py`.

Реалізовані команди:

- `status` — перевірка підключення до БД, отримання версії PostgreSQL та кількості таблиць.
- `backup` — створення резервної копії бази даних.
- `restore` — відновлення бази даних із резервної копії.

Відновлення дозволено лише в окрему базу даних `smartnutrition_lab3_restore`.

## Запуск серверної частини

```bash
python3.12 -m venv .venv
source .venv/bin/activate
python -m pip install -r requirements-postgresql.txt
```

Перед запуском необхідно налаштувати PostgreSQL та створити локальний файл `.env` із параметрами підключення та секретним ключем JWT.

```bash
python -m uvicorn app.main:app --env-file .env --host 127.0.0.1 --port 8000
```

Документація API: http://127.0.0.1:8000/docs

## Команди адміністрування

Перевірка стану бази даних:

```bash
python -m app.admin status \
  --database smartnutrition \
  --user smartnutrition_user
```

Створення резервної копії:

```bash
mkdir -p -m 700 ~/Desktop/SmartNutrition-Lab3-Backups

python -m app.admin backup \
  --database smartnutrition \
  --user smartnutrition_user \
  --file "$HOME/Desktop/SmartNutrition-Lab3-Backups/lab3-backup.dump"
```

Відновлення в попередньо створену порожню базу даних:

```bash
python -m app.admin restore \
  --database smartnutrition_lab3_restore \
  --user smartnutrition_test_user \
  --file "$HOME/Desktop/SmartNutrition-Lab3-Backups/lab3-backup.dump"
```

Паролі вводяться під час виконання команд. Резервні копії та конфіденційні дані не зберігаються в репозиторії.

## Результати тестування

15.12.2026 проведено тестування серверної частини з використанням PostgreSQL.

- До внесення змін: 219 успішних тестів.
- Після внесення змін: 226 успішних тестів, одне попередження.
- Додано 7 модульних тестів адміністративного модуля.
- Створено та відновлено резервну копію PostgreSQL.
- Перевірено відповідність кількості записів у всіх 11 таблицях.
- Перевірено коректність метаданих експорту JSON.

Помилок під час фінального автоматизованого тестування не зафіксовано.
## Відеодемонстрація

https://youtu.be/PDHfKUvk710
