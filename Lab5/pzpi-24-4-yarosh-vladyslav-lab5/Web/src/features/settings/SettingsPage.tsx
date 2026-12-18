
import { useEffect, useState } from 'react';
import type { Goals } from '../../core/types/common';
import { Icon } from '../../core/ui/Icon';
import { Card } from '../../core/ui/Card';
import { Button } from '../../core/ui/Button';
import { Field } from '../../core/ui/Field';
import { ProfileAvatarCard } from './ProfileAvatarCard';
import type { AccountAvatarState } from './useAccountAvatar';
import type { ThemeMode } from '../../core/theme/themeMode';

export function SettingsPage({ dark, setThemeMode, goals, saveGoals, notify, loading, error, reload, avatar }: {
  avatar: AccountAvatarState;
  dark: boolean;
  themeMode: ThemeMode;
  setThemeMode: (mode: ThemeMode) => void;
  goals: Goals;
  saveGoals: (v: Goals) => Promise<void>;
  notify: (s: string) => void;
  loading: boolean;
  error: string;
  reload: () => void;
}) {
  const [local, setLocal] = useState(goals);
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState('');
  const [checkingApi, setCheckingApi] = useState(false);
  const [apiStatus, setApiStatus] = useState<{ ok: boolean; message: string } | null>(null);

  useEffect(() => { setLocal(goals); }, [goals]);

  async function save() {
    if (
      Object.values(local).some(v => !Number.isFinite(v) || v < 0) ||
      local.calories <= 0 || local.calories > 20000 ||
      local.protein > 2000 || local.carbs > 2000 || local.fat > 2000
    ) {
      setFormError('Перевірте значення: калорії від 1 до 20000, інші значення від 0 до 2000.');
      return;
    }

    setSaving(true);
    setFormError('');

    try {
      await saveGoals(local);
      notify('Орієнтири збережено');
    } catch (err) {
      setFormError(
        err instanceof Error
          ? err.message
          : 'Не вдалося зберегти налаштування'
      );
    } finally {
      setSaving(false);
    }
  }

  async function checkApi() {
    setCheckingApi(true);
    setApiStatus(null);

    try {
      const response = await fetch('/health', { cache: 'no-store' });

      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }

      const data: { status?: string } = await response.json();

      if (data.status !== 'ok') {
        throw new Error('Неочікувана відповідь сервера');
      }

      setApiStatus({ ok: true, message: 'API працює успішно!' });
      notify('API працює успішно!');
    } catch (err) {
      setApiStatus({
        ok: false,
        message: `Не вдалося підключитися до API: ${
          err instanceof Error ? err.message : 'Невідома помилка'
        }`,
      });
    } finally {
      setCheckingApi(false);
    }
  }

  return <div className="settings-layout">
    <div className="page-stack">
      <ProfileAvatarCard avatar={avatar}/>
      <Card>
        <div className="settings-head">
          <div className="settings-icon">
            <Icon name="target" />
          </div>
          <div>
            <h3>Добові орієнтири</h3>
            <p>Спільні налаштування облікового запису для Web та Android</p>
          </div>
        </div>

        {loading && (
          <p className="muted" role="status">
            Завантажуємо налаштування…
          </p>
        )}

        {error && (
          <div className="error-box" role="alert">
            {error}{' '}
            <button className="text-btn" onClick={reload}>
              Повторити
            </button>
          </div>
        )}

        {formError && (
          <div className="error-box" role="alert">
            {formError}
          </div>
        )}

        <div className="form-grid four">
          {(['calories', 'protein', 'carbs', 'fat'] as const).map(k =>
            <Field
              key={k}
              label={{
                calories: 'Калорії, ккал',
                protein: 'Білки, г',
                carbs: 'Вуглеводи, г',
                fat: 'Жири, г'
              }[k]}
            >
              <input
                type="number"
                min={k === 'calories' ? 1 : 0}
                max={k === 'calories' ? 20000 : 2000}
                step={1}
                value={local[k]}
                onChange={e =>
                  setLocal({ ...local, [k]: Number(e.target.value) })
                }
              />
            </Field>
          )}
        </div>

        <p className="muted">
          Значення зберігаються на сервері для поточного облікового
          запису. Це налаштування, а не рекомендації щодо харчування.
        </p>

        <Button
          icon="check"
          disabled={saving || loading || !!error}
          onClick={() => { void save(); }}
        >
          {saving ? 'Зберігаємо…' : 'Зберегти на сервері'}
        </Button>
      </Card>

      <Card>
        <div className="settings-head">
          <div className="settings-icon">
            <Icon name="settings" />
          </div>
          <div>
            <h3>Одиниці вимірювання</h3>
            <p>Єдиний формат у поточній версії</p>
          </div>
        </div>

        <div className="setting-row">
          <div>
            <b>Метричні</b>
            <span>
              Грами (г), кілограми (кг), кілокалорії (ккал).
              Інші одиниці — в наступних версіях.
            </span>
          </div>
          <span className="success-chip">Активно</span>
        </div>
      </Card>
    </div>

    <div className="page-stack">
      <Card>
        <div className="settings-head">
          <div className="settings-icon">
            <Icon name="theme" />
          </div>
          <div>
            <h3>Вигляд</h3>
            <p>Тема автоматично підлаштовується під пристрій. Її можна змінити вручну до наступної зміни системної теми або повторного входу.</p>
          </div>
        </div>

        <div className="theme-choices" role="group" aria-label="Тема застосунку">
          <button
            type="button"
            className={!dark ? 'active' : ''}
            aria-pressed={!dark}
            onClick={() => setThemeMode('light')}
          >
            <span className="theme-preview light-preview" />
            <b>Світла</b>
          </button>

          <button
            type="button"
            className={dark ? 'active' : ''}
            aria-pressed={dark}
            onClick={() => setThemeMode('dark')}
          >
            <span className="theme-preview dark-preview" />
            <b>Темна</b>
          </button>
        </div>
      </Card>

      <Card>
        <div className="settings-head">
          <div className="settings-icon">
            <Icon name="sync" />
          </div>
          <div>
            <h3>Підключення до сервера</h3>
            <p>Спільний сервер FastAPI для Web та Android</p>
          </div>
        </div>

        <p className="muted">
          Каталог, щоденник, рецепти, аналітика та налаштування
          використовують спільний сервер FastAPI та базу даних PostgreSQL.
          Дані поточного облікового запису доступні у Web та Android
          після оновлення з сервера.
        </p>

        <p className="muted">
          Для роботи потрібне активне підключення до API.
          Автономний режим та офлайн-синхронізація поки не реалізовані.
        </p>

        <Button
          variant="secondary"
          icon="sync"
          disabled={checkingApi}
          onClick={() => { void checkApi(); }}
        >
          {checkingApi ? 'Перевіряємо…' : 'Перевірити API'}
        </Button>

        {apiStatus && (
          <div
            role={apiStatus.ok ? 'status' : 'alert'}
            className={apiStatus.ok ? 'success-chip' : 'error-box'}
          >
            {apiStatus.message}
          </div>
        )}
      </Card>

      <Card className="about-card">
        <b>SmartNutrition Web</b>
        <span>React + TypeScript + FastAPI + PostgreSQL</span>

        <p>
          SmartNutrition — система з вебверсією та мобільним
          застосунком Android, які використовують спільний сервер.
          Облікові записи та особисті дані зберігаються на сервері
          окремо для кожного користувача.
        </p>

        <p>
          Підключення розумних ваг ESP32 через Bluetooth
          та автономний режим перебувають у розробці.
        </p>
      </Card>
    </div>
  </div>;
}
