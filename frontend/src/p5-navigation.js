export function operationalLinks(session) {
  if (!session) return [];
  const links = [{ href: '/alertas/', label: 'Alertas' }];
  if (session.roles.some(r => ['MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO'].includes(r))) {
    links.push({ href: '/integracion/', label: 'Datos de máquina simulada' });
  }
  if (session.roles.includes('SUPERVISION_PRODUCCION')) {
    links.push({ href: '/integracion/ordenes/', label: 'Órdenes simuladas' });
  }
  return links;
}
