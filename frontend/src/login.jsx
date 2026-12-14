import { useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { Icon } from './ui.jsx';
import './style.css';
import './login.css';

const params = new URLSearchParams(location.search);

function Login() {
  const [csrf, setCsrf] = useState(null);
  const [connectionError, setConnectionError] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    async function prepare() {
      setConnectionError(false);
      try {
        const response = await fetch('/login/csrf', {
          credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
          headers: { Accept: 'application/json' },
        });
        if (!response.ok) throw new Error('No se pudo preparar el formulario.');
        const token = await response.json();
        if (!token.parameterName || !token.token) throw new Error('El formulario no está listo.');
        if (!controller.signal.aborted) setCsrf(token);
      } catch {
        if (!controller.signal.aborted) setConnectionError(true);
      }
    }
    prepare();
    return () => controller.abort();
  }, [attempt]);

  return <main className="access-shell">
    <header className="access-brand">
      <div className="brand"><span className="brand-mark"><Icon name="factory" size={25} /></span>Optifactory</div>
    </header>
    <section className="access-content" aria-labelledby="access-title">
      <h1 id="access-title">Iniciar sesión</h1>
      <p className="muted">Usa tu cuenta para ingresar al panel operativo.</p>
      {params.has('error') && <p className="access-feedback" role="alert">No se pudo iniciar sesión. Revisa tu usuario y contraseña.</p>}
      {!params.has('error') && params.has('logout') && <p className="access-feedback success" role="status">Cerraste sesión.</p>}
      {!params.has('error') && params.has('expired') && <p className="access-feedback" role="status">Tu sesión terminó. Vuelve a ingresar.</p>}
      <form action="/login" method="post" aria-busy={submitting} onSubmit={event => {
        if (!csrf || submitting) event.preventDefault();
        else setSubmitting(true);
      }}>
        {csrf && <input type="hidden" name={csrf.parameterName} value={csrf.token} />}
        <label>Usuario<input name="username" autoComplete="username" autoCapitalize="none" required /></label>
        <label>Contraseña<input type="password" name="password" autoComplete="current-password" required /></label>
        <button className="primary" type="submit" disabled={!csrf || submitting}>
          {submitting ? 'Ingresando…' : 'Ingresar'}
        </button>
      </form>
      {connectionError && <div className="access-feedback" role="alert">
        <p>No se pudo preparar el inicio de sesión.</p>
        <button onClick={() => setAttempt(value => value + 1)}>Reintentar</button>
      </div>}
    </section>
  </main>;
}

createRoot(document.getElementById('root')).render(<Login />);
