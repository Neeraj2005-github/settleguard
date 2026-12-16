import { ChevronRight, LogOut, Menu, X } from 'lucide-react'
import { useState } from 'react'
import { Link, NavLink, Outlet, useLocation } from 'react-router'
import { landingPath, workspacePages } from '../app/workspace'
import { useAuth } from '../auth/context'
import { Brand } from '../components/PageElements'

export function AppShell() {
  const { account, logout } = useAuth()
  const { pathname } = useLocation()
  const [menuOpen, setMenuOpen] = useState(false)
  if (!account) return null

  const pages = workspacePages.filter((page) => !page.role || page.role === account.role)
  const current = pages.find((page) => page.path === pathname || pathname.startsWith(`${page.path}/`))?.title
    ?? (pathname === '/forbidden' ? 'Access denied' : 'Page not found')

  return (
    <div className="app-shell">
      <a href="#main-content" className="skip-link">Skip to content</a>
      <aside className="sidebar">
        <div className="sidebar-brand">
          <Link to={landingPath(account.role)} onClick={() => setMenuOpen(false)}><Brand /></Link>
          <button type="button" className="menu-toggle" onClick={() => setMenuOpen(!menuOpen)}
            aria-label={menuOpen ? 'Close navigation' : 'Open navigation'} aria-expanded={menuOpen} aria-controls="workspace-nav">
            {menuOpen ? <X size={22} aria-hidden /> : <Menu size={22} aria-hidden />}
          </button>
        </div>
        <nav id="workspace-nav" aria-label="Workspace" className={`workspace-nav${menuOpen ? ' menu-open' : ''}`}>
          {pages.map(({ path, title, icon: Icon }) => (
            <NavLink key={path} to={path} onClick={() => setMenuOpen(false)}>
              <Icon size={19} strokeWidth={1.75} aria-hidden /> <span>{title}</span>
            </NavLink>
          ))}
        </nav>
      </aside>

      <div className="app-body">
        <header className="workspace-header">
          <nav aria-label="Breadcrumb" className="breadcrumb">
            <span>Workspace</span><ChevronRight size={15} aria-hidden /><span aria-current="page">{current}</span>
          </nav>
          <div className="account-bar">
            <span className="account-initial" aria-hidden>{account.username.charAt(0).toUpperCase()}</span>
            <span className="account-identity"><strong>{account.username}</strong><span>{account.role}</span></span>
            <button type="button" className="button button-quiet" onClick={() => logout()}>
              <LogOut size={16} aria-hidden /> Sign out
            </button>
          </div>
        </header>
        <main className="workspace-content" id="main-content" tabIndex={-1}>
          <Outlet />
        </main>
      </div>
    </div>
  )
}
