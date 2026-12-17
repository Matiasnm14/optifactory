import { useCallback, useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { api, resources, useRequest } from './api.js';
import { Equipment } from './equipment.jsx';
import { Inventory } from './inventory.jsx';
import { Catalogs, accessibleCatalogs } from './catalogs.jsx';
import { lotLabel, normalize } from './metrics.js';
import { People } from './people.jsx';
import { Quality, qualityTabs } from './quality.jsx';
import { Production } from './production.jsx';
import { Scenarios } from './scenarios.jsx';
import { Summary } from './summary.jsx';
import { RoleManagement } from './role-management.jsx';
import { OperationIndicators } from './operation-indicators.jsx';
import { operationalLinks } from './p5-navigation.js';
import { SafetyEnvironment } from './safety-environment.jsx';
import { Dialog, Empty, Icon, Notice, Query } from './ui.jsx';
import './style.css';

const routes = {
  resumen: { label: 'Resumen', View: Summary }, produccion: { label: 'Producción', View: Production },
  calidad: { label: 'Calidad', View: Quality },
  equipos: { label: 'Equipos', View: Equipment }, inventario: { label: 'Inventario', View: Inventory },
  personal: { label: 'Personal y calidad', View: People }, escenarios: { label: 'Escenarios', View: Scenarios },
  catalogos: { label: 'Catálogos', View: Catalogs },
  roles: { label: 'Roles y permisos', View: RoleManagement },
  indicadores: { label: 'Indicadores', View: OperationIndicators },
  seguridad: { label: 'Seguridad y ambiente', View: SafetyEnvironment },
};

function readLocation() {
  const [name, id] = location.hash.slice(1).split('/');
  if (name === 'linea') return { section: 'resumen', id };
  return { section: Object.hasOwn(routes, name) ? name : 'resumen', id };
}

function navigate(section, id) {
  location.hash = id ? `${section}/${encodeURIComponent(id)}` : section;
}

const loadSession = signal => api('/api/v1/sesion', { signal });
const searchSources = ['ordenes-produccion', 'maquinas', 'lotes', 'inspecciones'];
const loadSearch = signal => resources([], searchSources, signal);

function SearchResults({ term, close, canTrace }) {
  const request = useRequest(loadSearch);
  const query = normalize(term);
  return <Dialog title={`Buscar «${term}»`} close={close}><Query request={request}>{data => {
    const inspected = new Set(data.inspecciones?.map(item => item.loteId));
    const groups = [
      { title: 'Órdenes', items: data['ordenes-produccion'], href: item => `#produccion/${item.id}` },
      { title: 'Equipos', items: data.maquinas, href: item => `#equipos/${item.id}` },
      { title: 'Lotes', items: data.lotes?.map(item => ({ ...item, codigo: lotLabel(item) })),
        href: item => canTrace || inspected.has(item.id) ? `#personal/${item.id}` : null },
    ].map(group => ({ ...group, matches: (group.items ?? []).filter(item =>
      normalize(`${item.codigo || ''} ${item.nombre || ''} ${item.identificadorExterno || ''}`).includes(query)) }));
    if (groups.every(group => !group.matches.length)) return <Empty>No hay coincidencias en los registros a los que tienes acceso.</Empty>;
    return <div className="search-results">{groups.filter(group => group.matches.length > 0).map(group => <section key={group.title}>
      <h3>{group.title}</h3>
      <ul>{group.matches.map(item => {
        const href = group.href(item);
        const title = [item.codigo, item.nombre].filter(Boolean).join(' · ') || item.identificadorExterno;
        return <li key={item.id}>{href ? <a href={href} onClick={close}>{title}<Icon name="arrow" /></a>
          : <div>{title}<small className="muted">Sin inspección visible</small></div>}</li>;
      })}</ul>
    </section>)}</div>;
  }}</Query></Dialog>;
}

function App() {
  const [route, setRoute] = useState(readLocation);
  const [menu, setMenu] = useState(false);
  const [filter, setFilter] = useState('');
  const [term, setTerm] = useState('');
  const [loggingOut, setLoggingOut] = useState(false);
  const [logoutError, setLogoutError] = useState(null);
  const session = useRequest(loadSession);
  const main = useRef(null);
  const previousRoute = useRef(route);
  const { label, View } = routes[route.section];
  const sections = { ...routes };
  if (!qualityTabs(session.data).length) delete sections.calidad;
  if (!session.data?.roles.includes('ADMIN')) delete sections.roles;
  if (!session.data?.roles.some(r => ['SUPERVISION_PRODUCCION', 'AUDITORIA'].includes(r))) delete sections.indicadores;
  useEffect(() => {
    const onHash = () => { setRoute(readLocation()); setMenu(false); };
    addEventListener('hashchange', onHash);
    return () => removeEventListener('hashchange', onHash);
  }, []);
  useEffect(() => {
    document.title = `${label} · Optifactory`;
    const previous = previousRoute.current;
    const changedSection = previous.section !== route.section;
    const changedProductionView = route.section === 'produccion' && previous.id !== route.id;
    if ((changedSection && !route.id) || changedProductionView) {
      main.current?.querySelector('h1')?.focus();
      window.scrollTo(0, 0);
    }
    previousRoute.current = route;
  }, [label, route.section, route.id]);
  const closeSearch = useCallback(() => setTerm(''), []);

  async function logout() {
    setLoggingOut(true);
    setLogoutError(null);
    try {
      const csrf = await api('/api/v1/csrf');
      const response = await fetch('/logout', { method: 'POST', headers: { [csrf.headerName]: csrf.token } });
      if (!response.ok) throw new Error('No se pudo cerrar la sesión. Inténtalo de nuevo.');
      location.assign('/login?logout');
    } catch (error) {
      if (error.status === 401) location.assign('/login');
      else setLogoutError(error);
      setLoggingOut(false);
    }
  }

  const user = session.data?.usuario;
  return <div className="shell">
    <a className="skip-link" href="#contenido" onClick={event => {
      event.preventDefault(); main.current?.focus();
    }}>Saltar al contenido</a>
    <aside className={`sidebar ${menu ? 'expanded' : ''}`}>
      <div className="brand-row"><a href="#resumen" className="brand" onClick={() => setMenu(false)}>
        <span className="brand-mark"><Icon name="factory" size={25} /></span>Optifactory</a>
        <button className="menu-toggle icon-button" onClick={() => setMenu(open => !open)} aria-controls="main-nav"
          aria-expanded={menu} aria-label={menu ? 'Cerrar menú' : 'Abrir menú'}><Icon name={menu ? 'close' : 'menu'} /></button></div>
      <nav id="main-nav" aria-label="Principal">
        {Object.entries(sections).filter(([key]) => key !== 'catalogos' || accessibleCatalogs(session.data).length > 0)
          .map(([key, item]) => <a key={key} href={`#${key}`} onClick={() => setMenu(false)}
          aria-current={key === route.section ? 'page' : undefined}>{item.label}</a>)}
        {operationalLinks(session.data).map(link => <a key={link.href} href={link.href} onClick={() => setMenu(false)}>{link.label}</a>)}
      </nav>
      <div className="sidebar-account">
        <div><small>Sesión de planta</small><strong>{user || 'Optifactory'}</strong></div>
        <button onClick={logout} disabled={loggingOut} className="icon-button" aria-label="Cerrar sesión" title="Cerrar sesión"><Icon name="logout" /></button>
      </div>
    </aside>
    <div className="workspace">
      <header className="topbar"><span>Planta principal <span className="breadcrumb-divider">/</span> <strong>{label}</strong></span>
        <form className="search" role="search" onSubmit={event => {
          event.preventDefault(); if (filter.trim()) setTerm(filter.trim());
        }}>
          <input aria-label="Buscar orden, equipo o lote" type="search" placeholder="Buscar orden, equipo o lote" value={filter}
            onChange={event => setFilter(event.target.value)} required />
          <button type="submit" aria-label="Buscar" className="icon-button"><Icon name="search" /></button>
        </form>
        {user && <span className="account-initials" title={user}>{user.slice(0, 2).toUpperCase()}</span>}
      </header>
      <main id="contenido" ref={main} tabIndex={-1} className="content">
        {logoutError && <Notice error={logoutError} retry={logout} />}
        {session.error && <Notice error={session.error} retry={session.refresh} />}
        <View key={route.section} id={route.id} session={session.data} navigate={navigate} />
      </main>
    </div>
    {term && <SearchResults key={term} term={term} canTrace={session.data?.roles.includes('CALIDAD')} close={closeSearch} />}
  </div>;
}

createRoot(document.getElementById('root')).render(<App />);
