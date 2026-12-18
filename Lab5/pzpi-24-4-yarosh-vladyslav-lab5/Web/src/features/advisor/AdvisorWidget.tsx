import { useEffect, useId, useMemo, useRef, useState } from 'react';
import type { FormEvent, ReactNode } from 'react';
import type { Product } from '../../core/types/common';
import { sessionVersion } from '../../core/api/httpClient';
import { advisorRepository } from '../../data/repositories/advisorRepository';
import type { AdvisorCuisine, AdvisorMessage, AdvisorContextResponse } from './advisor.types';
import { readAdvisorState, writeAdvisorState, advisorContextKey } from './advisorSessionState';
import './advisor.css';

const cuisines: { value: AdvisorCuisine; label: string }[] = [
  { value: 'any', label: 'Без переваг' },
  { value: 'ukrainian', label: 'Українська кухня' },
  { value: 'italian', label: 'Італійська кухня' },
  { value: 'asian', label: 'Азійська кухня' },
  { value: 'mediterranean', label: 'Середземноморська кухня' },
];
const MAX_PRODUCTS = 12;
const MAX_MESSAGE = 3000;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const errorText = (error: unknown) => error instanceof Error ? error.message : 'Не вдалося виконати запит. Спробуйте пізніше.';

function Sparkles() {
  return (
    <svg viewBox="0 0 24 24" width="28" height="28" fill="none"
      stroke="currentColor" strokeWidth="1.6" strokeLinecap="round"
      strokeLinejoin="round" aria-hidden="true">
      <path d="M12 3.5L14.2 9.8L20.5 12L14.2 14.2L12 20.5L9.8 14.2L3.5 12L9.8 9.8L12 3.5Z" />
    </svg>
  );
}


// Render a small Markdown subset as React text/elements only. No HTML or links
// from model output are interpreted, and the original chat history is unchanged.
function inlineMarkdown(text: string): ReactNode[] {
  const pattern = /(`[^`\n]+`|\*\*[^*\n]+\*\*|__[^_\n]+__|\*[^*\n]+\*|_[^_\n]+_)/g;
  const nodes: ReactNode[] = [];
  let offset = 0;
  for (const match of text.matchAll(pattern)) {
    const index = match.index ?? 0;
    const token = match[0];
    if (index > offset) nodes.push(text.slice(offset, index));
    if (token.startsWith('`')) nodes.push(<code key={index}>{token.slice(1, -1)}</code>);
    else if (token.startsWith('**') || token.startsWith('__')) nodes.push(<strong key={index}>{token.slice(2, -2)}</strong>);
    else nodes.push(<em key={index}>{token.slice(1, -1)}</em>);
    offset = index + token.length;
  }
  if (offset < text.length) nodes.push(text.slice(offset));
  return nodes;
}

function MarkdownMessage({ content }: { content: string }) {
  const lines = content.replace(/\r\n?/g, '\n').split('\n');
  const blocks: ReactNode[] = [];
  const listItem = (line: string) => /^\s*(?:([-*+])|(\d{1,6})[.)])\s+(.+)$/.exec(line);
  const heading = (line: string) => /^\s{0,3}#{1,6}\s+(.+)$/.exec(line);
  const divider = (line: string) => /^\s{0,3}(?:-{3,}|\*{3,}|_{3,})\s*$/.test(line);
  const fence = (line: string) => /^\s{0,3}```/.test(line);
  let i = 0;
  while (i < lines.length) {
    const start = i;
    const line = lines[i];
    if (!line.trim()) { i++; continue; }
    if (fence(line)) {
      const code: string[] = [];
      i++;
      while (i < lines.length && !fence(lines[i])) code.push(lines[i++]);
      if (i < lines.length) i++;
      blocks.push(<pre key={start}><code>{code.join('\n')}</code></pre>);
      continue;
    }
    const title = heading(line);
    if (title) {
      blocks.push(<h3 key={start}>{inlineMarkdown(title[1])}</h3>);
      i++;
      continue;
    }
    if (divider(line)) { blocks.push(<hr key={start}/>); i++; continue; }
    const item = listItem(line);
    if (item) {
      const ordered = item[2] !== undefined;
      const items: ReactNode[] = [];
      while (i < lines.length) {
        const next = listItem(lines[i]);
        if (!next || (next[2] !== undefined) !== ordered) break;
        items.push(<li key={i}>{inlineMarkdown(next[3])}</li>);
        i++;
      }
      blocks.push(ordered ? <ol key={start} start={Number(item[2])}>{items}</ol> : <ul key={start}>{items}</ul>);
      continue;
    }
    const paragraph = [line];
    i++;
    while (i < lines.length && lines[i].trim() && !listItem(lines[i]) && !heading(lines[i]) && !divider(lines[i]) && !fence(lines[i])) {
      paragraph.push(lines[i++]);
    }
    blocks.push(<p key={start}>{paragraph.map((part, index) => <span key={index}>{index > 0 && <br/>}{inlineMarkdown(part)}</span>)}</p>);
  }
  return <div className="sn-advisor-markdown">{blocks}</div>;
}

type Props = {
  accountKey: string;
  products: Product[];
  catalogStatus: 'loading' | 'ready' | 'error';
  initialDate: string;
  blocked?: boolean;
};

export function AdvisorWidget({ accountKey, products, catalogStatus, initialDate, blocked = false }: Props) {
  const [restored] = useState(() => readAdvisorState(accountKey, initialDate));
  const [ownerVersion] = useState(sessionVersion);
  const id = useId();
  const launcher = useRef<HTMLButtonElement>(null);
  const closeButton = useRef<HTMLButtonElement>(null);
  const chatMessages = useRef<HTMLDivElement>(null);
  const pending = useRef(false);
  const [open, setOpen] = useState(restored.open);
  const [tab, setTab] = useState<'chat' | 'ideas'>(restored.tab);
  const [messages, setMessages] = useState<AdvisorMessage[]>(restored.messages);
  const [draft, setDraft] = useState(restored.draft);
  const chatConsentVersion = useRef<number | null>(null);
  const consentDialog = useRef<HTMLDialogElement>(null);
  const [consentRequest, setConsentRequest] = useState<{ version: number; content: string } | null>(null);
  const [chatError, setChatError] = useState('');
  const [chatBusy, setChatBusy] = useState(false);
  const [query, setQuery] = useState(restored.query);
  const [selected, setSelected] = useState<string[]>(restored.selected);
  const [cuisine, setCuisine] = useState<AdvisorCuisine>(restored.cuisine);
  // The advisor date is independent of navigation in the main application.
  const [date, setCustomDate] = useState(restored.date);
  const [consent, setConsent] = useState(false);
  const [savedResult, setSavedResult] = useState<{ key: string; value: AdvisorContextResponse } | null>(restored.result);
  const [ideaError, setIdeaError] = useState('');
  const [ideaBusy, setIdeaBusy] = useState(false);
  const available = useMemo(() => products.filter(p => typeof p.id === 'string' && UUID.test(p.id)), [products]);
  const availableIds = useMemo(() => new Set(available.map(p => String(p.id))), [available]);
  const chosen = useMemo(() => selected.filter(pid => availableIds.has(pid)), [selected, availableIds]);
  const contextKey = advisorContextKey(date, cuisine, selected);
  const latestContext = useRef(contextKey);
  const previousContext = useRef(contextKey);
  useEffect(() => { latestContext.current = contextKey; }, [contextKey]);
  const result = savedResult?.key === contextKey && (catalogStatus !== 'ready' || chosen.length === selected.length) ? savedResult.value : null;
  const filtered = useMemo(() => {
    const q = query.trim().toLocaleLowerCase('uk');
    return available.filter(p => `${p.name} ${p.brand ?? ''}`.toLocaleLowerCase('uk').includes(q));
  }, [available, query]);
  const busy = chatBusy || ideaBusy;

  useEffect(() => {
    if (catalogStatus === 'ready') setSelected(old => {
      const next = old.filter(pid => availableIds.has(pid));
      return next.length === old.length ? old : next;
    });
  }, [availableIds, catalogStatus]);
  useEffect(() => {
    if (previousContext.current === contextKey) return;
    previousContext.current = contextKey;
    setSavedResult(null); setConsent(false); setIdeaError('');
  }, [contextKey]);
  useEffect(() => {
    if (sessionVersion() !== ownerVersion) return;
    writeAdvisorState(accountKey, { open, tab, messages, draft, query, selected, cuisine, date, result: savedResult?.key === contextKey ? savedResult : null });
  }, [accountKey, ownerVersion, open, tab, messages, draft, query, selected, cuisine, date, savedResult, contextKey]);
  useEffect(() => {
    if (open && !blocked) closeButton.current?.focus();
  }, [open, blocked]);
  useEffect(() => {
    if (!open || blocked || tab !== 'chat') return;
    const container = chatMessages.current;
    if (!container) return;
    const latest = container.lastElementChild;
    // For long replies, show the beginning; for short replies, show the bottom.
    // Scroll only the chat, never the underlying page.
    if (!chatBusy && latest instanceof HTMLElement && latest.classList.contains('assistant') && latest.offsetHeight > container.clientHeight - 24) {
      container.scrollTop += latest.getBoundingClientRect().top - container.getBoundingClientRect().top - 12;
    } else {
      container.scrollTop = container.scrollHeight;
    }
  }, [open, blocked, tab, messages, chatBusy]);
  useEffect(() => {
    if (!open || blocked) return;
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape' && !event.defaultPrevented && !consentDialog.current?.open) {
        setOpen(false); launcher.current?.focus();
      }
    }
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, blocked]);

  useEffect(() => {
    if (!open || blocked || tab !== 'chat') setConsentRequest(null);
  }, [open, blocked, tab]);
  useEffect(() => {
    const dialog = consentDialog.current;
    if (consentRequest && dialog && !dialog.open) dialog.showModal();
    return () => { if (dialog?.open) dialog.close(); };
  }, [consentRequest, open, blocked, tab]);

  function close() { setConsentRequest(null); setOpen(false); launcher.current?.focus(); }
  function toggleProduct(pid: string) {
    setSelected(old => old.includes(pid) ? old.filter(x => x !== pid) : old.length < MAX_PRODUCTS ? [...old, pid] : old);
  }

  function requestChat(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const content = draft.trim();
    if (pending.current || busy || consentRequest || !content || content.length > MAX_MESSAGE) return;
    const version = sessionVersion();
    if (chatConsentVersion.current !== version) {
      setConsentRequest({ version, content });
      return;
    }
    void sendChat(content, version);
  }

  function confirmChat() {
    const request = consentRequest;
    setConsentRequest(null);
    if (!request || !open || blocked || tab !== 'chat' || busy || pending.current ||
        request.version !== sessionVersion() || request.content !== draft.trim()) return;
    chatConsentVersion.current = request.version;
    void sendChat(request.content, request.version);
  }

  async function sendChat(content: string, version: number) {
    if (pending.current || chatConsentVersion.current !== version || version !== sessionVersion() || !content || content.length > MAX_MESSAGE) return;
    const outgoing: AdvisorMessage = { role: 'user', content };
    // Keep at most six completed turns plus the new user message (API limit: 13).
    const history = [...messages.slice(-12), outgoing];
    pending.current = true;
    setChatBusy(true); setChatError('');
    try {
      const response = await advisorRepository.chat(history);
      if (sessionVersion() !== version) return;
      setMessages([...history, { role: 'assistant', content: response.reply }]);
      setDraft('');
    } catch (error) {
      if (sessionVersion() === version) setChatError(errorText(error));
    } finally {
      pending.current = false;
      if (sessionVersion() === version) setChatBusy(false);
    }
  }

  async function generate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending.current || !consent || !date || catalogStatus !== 'ready' || chosen.length < 1 || chosen.length > MAX_PRODUCTS) return;
    const version = sessionVersion();
    pending.current = true;
    setIdeaBusy(true); setIdeaError(''); setSavedResult(null); setConsent(false);
    try {
      const response = await advisorRepository.context({ date, product_ids: chosen, cuisine, share_with_ai: true });
      if (sessionVersion() === version && latestContext.current === contextKey) setSavedResult({ key: contextKey, value: response });
    } catch (error) {
      if (sessionVersion() === version && latestContext.current === contextKey) setIdeaError(errorText(error));
    } finally {
      pending.current = false;
      if (sessionVersion() === version) setIdeaBusy(false);
    }
  }

  if (blocked) return null;
  return <div className="sn-advisor">
    {open && <section className="sn-advisor-panel" id={`${id}-panel`} role="dialog" aria-labelledby={`${id}-title`}>
      <header className="sn-advisor-header">
        <Sparkles/>
        <div><h2 id={`${id}-title`}>SmartNutrition AI</h2><p>Ваш кулінарний помічник</p></div>
        <button ref={closeButton} type="button" className="sn-advisor-close" onClick={close} aria-label="Згорнути ШІ-порадник">×</button>
      </header>
      <div className="sn-advisor-tabs" aria-label="Режим ШІ-порадника">
        <button type="button" aria-pressed={tab === 'chat'} onClick={() => setTab('chat')}>Чат</button>
        <button type="button" aria-pressed={tab === 'ideas'} onClick={() => setTab('ideas')}>Ідеї страв</button>
      </div>
      {tab === 'chat' ? <div className="sn-advisor-chat">
        <div ref={chatMessages} className="sn-advisor-messages" role="log" aria-label="Повідомлення чату" aria-live="polite">
          <p className="sn-advisor-message assistant">Вітаю! Можу запропонувати кулінарні ідеї та допомогти з питаннями про приготування страв.</p>
          {messages.map((m, i) => m.role === 'assistant'
            ? <div key={i} className="sn-advisor-message assistant"><MarkdownMessage content={m.content}/></div>
            : <p key={i} className="sn-advisor-message user">{m.content}</p>)}
          {chatBusy && <p className="sn-advisor-message user">{draft.trim()}</p>}
          {chatBusy && <p role="status" className="sn-advisor-muted">ШІ-порадник готує відповідь…</p>}
        </div>
        <form className="sn-advisor-chat-form" onSubmit={requestChat}>
          <div className="sn-advisor-compose">
            <textarea rows={2} value={draft} maxLength={MAX_MESSAGE} disabled={busy} onChange={e => setDraft(e.target.value)} aria-label="Повідомлення" placeholder="Напишіть повідомлення…"/>
            <button className="sn-advisor-send" type="submit" aria-label="Надіслати повідомлення" disabled={busy || !!consentRequest || !draft.trim()}><svg width="21" height="21" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m22 2-7 20-4-9-9-4 20-7ZM22 2 11 13"/></svg></button>
          </div>
          {chatError && <p className="sn-advisor-error" role="alert">{chatError}</p>}
          <button type="button" className="sn-advisor-link" disabled={busy} onClick={() => { setMessages([]); setDraft(''); setChatError(''); }}>Очистити чат</button>
        </form>
      </div> : <form className="sn-advisor-ideas" onSubmit={generate}>
        <label className="sn-advisor-field">Огляд щоденника за датою<input type="date" value={date} required disabled={busy} onChange={e => setCustomDate(e.target.value)}/></label>
        <label className="sn-advisor-field">Оберіть продукти<input type="search" placeholder="Пошук у каталозі…" value={query} onChange={e => setQuery(e.target.value)}/></label>
        <div className="sn-advisor-products" aria-label="Продукти з каталогу">
          {catalogStatus !== 'ready' ? <p className="sn-advisor-muted">{catalogStatus === 'loading' ? 'Завантаження каталогу…' : 'Каталог недоступний. Оновіть його та спробуйте ще раз.'}</p> : filtered.length === 0 ? <p className="sn-advisor-muted">Продуктів не знайдено.</p> : filtered.map(p => {
            const pid = String(p.id), checked = chosen.includes(pid);
            return <label key={pid} className="sn-advisor-check sn-advisor-product"><input type="checkbox" checked={checked} disabled={busy || (!checked && chosen.length >= MAX_PRODUCTS)} onChange={() => toggleProduct(pid)}/><span>{p.name}{p.brand && <small>{p.brand}</small>}</span></label>;
          })}
        </div>
        <div className="sn-advisor-selection"><span>Обрано: {chosen.length} з {MAX_PRODUCTS}</span><button type="button" className="sn-advisor-link" disabled={busy || chosen.length === 0} onClick={() => setSelected([])}>Очистити</button></div>
        <label className="sn-advisor-field">Кулінарні вподобання<select value={cuisine} disabled={busy} onChange={e => setCuisine(e.target.value as AdvisorCuisine)}>{cuisines.map(c => <option key={c.value} value={c.value}>{c.label}</option>)}</select></label>
        <label className="sn-advisor-check"><input type="checkbox" checked={consent} disabled={busy} onChange={e => setConsent(e.target.checked)}/><span>Погоджуюся на передавання вибраних даних (назв продуктів, кухні та узагальненої інформації про щоденник за датою) до Google Gemini.</span></label>
        <button className="sn-advisor-generate" type="submit" disabled={busy || !date || !consent || chosen.length === 0 || catalogStatus !== 'ready'}>{ideaBusy ? 'Генеруємо ідеї…' : 'Згенерувати ідеї страв'}</button>
        {ideaBusy && <p role="status" className="sn-advisor-muted">Зачекайте на відповідь…</p>}
        {ideaError && <p className="sn-advisor-error" role="alert">{ideaError}</p>}
        {result && <div className="sn-advisor-results" aria-live="polite">
          <h3>Огляд щоденника</h3><p className="sn-advisor-summary">{result.summary}</p>
          {result.source === 'local' ? <p role="status" className="sn-advisor-notice">ШІ-порадник тимчасово недоступний. Спробуйте пізніше.</p> : <><h3>Ідеї страв</h3>{result.ideas.map((idea, index) => <article key={index} className="sn-advisor-idea"><h4>{idea.title}</h4><p>{idea.description}</p><div className="sn-advisor-ingredients">{idea.ingredients.map((ingredient, i) => <span key={i}>{ingredient}</span>)}</div></article>)}{result.ideas.length === 0 && <p className="sn-advisor-muted">Ідей не отримано.</p>}<p className="sn-advisor-muted">В описах можуть бути додаткові інгредієнти, яких немає у вибраному списку.</p></>}
        </div>}
      </form>}
      {tab === 'chat' && consentRequest && <dialog ref={consentDialog} className="sn-advisor-consent-dialog"
        aria-labelledby={`${id}-consent-title`} aria-describedby={`${id}-consent-description`}
        onCancel={event => { event.preventDefault(); setConsentRequest(null); }}>
        <h3 id={`${id}-consent-title`}>Використання Google Gemini</h3>
        <p id={`${id}-consent-description`}>Для відповідей ШІ-порадник надсилає ваше повідомлення та до 12 попередніх повідомлень чату до Google Gemini. Не додавайте особисті дані. Згода діє до виходу з облікового запису.</p>
        <div className="sn-advisor-consent-actions">
          <button type="button" className="sn-advisor-consent-cancel" autoFocus onClick={() => setConsentRequest(null)}>Скасувати</button>
          <button type="button" className="sn-advisor-consent-accept" onClick={confirmChat}>Погоджуюся</button>
        </div>
      </dialog>}
      <footer className="sn-advisor-footer">Google Gemini · ШІ може помилятися</footer>
    </section>}
    <button ref={launcher} className="sn-advisor-launcher" type="button" title="ШІ-порадник" aria-label={open ? 'Згорнути ШІ-порадник' : 'Відкрити ШІ-порадник'} aria-expanded={open} aria-controls={open ? `${id}-panel` : undefined} onClick={() => open ? close() : setOpen(true)}>{open ? <span aria-hidden="true">×</span> : <Sparkles/>}</button>
  </div>;
}
