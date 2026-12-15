import { useEffect, useRef, useState } from 'react';
import { formatNumber, formatPercent, stateLabel } from './metrics.js';

export function Icon({ name, size = 18 }) {
  const paths = {
    factory: <><path d="M3 21V9l6 3V8l6 4V5h4l2 16H3Z"/><path d="M7 17h1m4 0h1m4 0h1M17 2h3"/></>,
    search: <><circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 4 4"/></>,
    refresh: <><path d="M20 7v5h-5M4 17v-5h5"/><path d="M6 7a7 7 0 0 1 12-.5L20 12M4 12l2 5.5A7 7 0 0 0 18 17"/></>,
    arrow: <path d="M5 12h14m-6-6 6 6-6 6"/>,
    close: <path d="m6 6 12 12M6 18 18 6"/>,
    menu: <path d="M4 6h16M4 12h16M4 18h16"/>,
    plus: <path d="M5 12h14m-7-7v14"/>,
    logout: <><path d="M10 4H5v16h5m4-13 5 5-5 5m-5-5h10"/></>,
  };
  return <svg aria-hidden="true" width={size} height={size} viewBox="0 0 24 24" fill="none"
    stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">{paths[name]}</svg>;
}

export function Heading({ title, description, action }) {
  return <header className="heading"><div><h1 tabIndex={-1}>{title}</h1><p>{description}</p></div>{action}</header>;
}

export function Panel({ title, meta, children, className = '' }) {
  return <section className={`panel ${className}`}>
    {title && <header className="panel-heading"><h2>{title}</h2>{meta && <span>{meta}</span>}</header>}
    {children}
  </section>;
}

export function Stats({ entries }) {
  return <section className="stats" aria-label="Indicadores">
    {entries.map(({ label, value, note, tone }) => <div key={label} className={tone || ''}>
      <span>{label}</span><strong>{value}</strong>{note && <small>{note}</small>}
    </div>)}
  </section>;
}

export function Badge({ state, tone, children }) {
  const palette = {
    OPERANDO: 'green', DISPONIBLE: 'green', EN_PRODUCCION: 'green', COMPLETADA: 'green',
    DETENIDA: 'red', NO_DISPONIBLE: 'red', PAUSADA: 'amber', MANTENIMIENTO: 'amber',
  };
  return <span className={`badge ${tone || palette[state] || 'neutral'}`}>{children ?? stateLabel(state)}</span>;
}

export function Progress({ value, label, annotation, segments = false, tone = '' }) {
  if (value == null) return <span className="muted">Sin avance registrado</span>;
  const visible = Math.min(100, Math.max(0, value));
  if (segments) return <div role="img" aria-label={`${label} · ${formatPercent(value)}`}
    className={`segments ${tone}`}>
    {Array.from({ length: 36 }, (_, index) => <i key={index} className={index < Math.round(visible * 36 / 100) ? 'filled' : ''} />)}
  </div>;
  return <div role="img" aria-label={annotation || `${label} · ${formatPercent(value)}`} className={`meter ${tone}`}>
    <i style={{ width: `${visible}%` }} />
  </div>;
}

export function Empty({ children }) {
  return <p className="empty">{children}</p>;
}

export function Notice({ error, retry, children, tone = 'red' }) {
  return <div className={`notice ${tone}`} role={error ? 'alert' : undefined}>
    <span className="notice-icon" aria-hidden="true">!</span>
    <div>{error?.message || children}</div>
    {error?.status === 401 ? <a className="button" href="/login">Ingresar</a>
      : retry && error?.status !== 403 && <button onClick={retry}>Reintentar</button>}
  </div>;
}

export function Query({ request, forbiddenMessage, children }) {
  if (request.error?.status === 403 && forbiddenMessage) {
    return <p className="empty" role="status">{forbiddenMessage}</p>;
  }
  if (request.error) return <Notice error={request.error} retry={request.refresh} />;
  if (!request.data) return <p className="empty" role="status">Cargando datos…</p>;
  return children(request.data);
}

export function Table({ headers, rows, row, empty, caption }) {
  if (!rows.length) return <Empty>{empty}</Empty>;
  return <div className="table-wrap" role="region" aria-label={caption} tabIndex={0}>
    <table><caption className="sr-only">{caption}</caption>
      <thead><tr>{headers.map(label => <th scope="col" key={label}>{label}</th>)}</tr></thead>
      <tbody>{rows.map(row)}</tbody>
    </table>
  </div>;
}

export function Dialog({ title, close, children, busy = false }) {
  const ref = useRef(null);
  useEffect(() => {
    const element = ref.current;
    element.showModal();
    return () => element.close();
  }, []);
  return <dialog ref={ref} aria-labelledby="dialog-title" onCancel={event => {
    event.preventDefault();
    if (!busy) close();
  }}>
    <header className="dialog-heading"><h2 id="dialog-title">{title}</h2>
      <button type="button" className="icon-button" aria-label="Cerrar" disabled={busy} onClick={close}><Icon name="close" /></button></header>
    <div className="dialog-content">{children}</div>
  </dialog>;
}

export function FormDialog({ title, close, onSave, onSaved, children, submitLabel = 'Guardar', submitDisabled = false }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const submitting = useRef(false);
  async function submit(event) {
    event.preventDefault();
    if (submitting.current || submitDisabled) return;
    const form = new FormData(event.currentTarget);
    submitting.current = true;
    setBusy(true);
    setError(null);
    try {
      const result = await onSave(form);
      onSaved(result);
    } catch (problem) {
      setError(problem);
      setBusy(false);
      submitting.current = false;
    }
  }
  return <Dialog title={title} close={close} busy={busy}>
    <form onSubmit={submit}>
      {error && <Notice error={error} />}
      <fieldset disabled={busy}>{children}</fieldset>
      <div className="form-actions"><button type="button" disabled={busy} onClick={close}>Cancelar</button>
        <button className="primary" disabled={busy || submitDisabled}>{busy ? 'Guardando…' : submitLabel}</button></div>
    </form>
  </Dialog>;
}

export function Select({ label, options, placeholder = 'Selecciona una opción', ...props }) {
  return <label>{label}<select {...props}>
    <option value="">{placeholder}</option>
    {options.map(([value, text]) => <option key={value} value={value}>{text}</option>)}
  </select></label>;
}

export function PageCount({ count, unit }) {
  return <footer className="panel-footer">{formatNumber(count)} {unit}</footer>;
}
