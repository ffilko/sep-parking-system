import { NavLink } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext.jsx'

export default function Layout({title, links=[], children}) {
    const {user, logout} = useAuth()
    return (
        <div className="page">
            <header className="topbar">
                <div className='brand'>
                    <strong>PSP - {title}</strong>
                    <nav>
                        {links.map((l) => (
                            <NavLink key={l.to} to={l.to}>{l.label}</NavLink>
                        ))}
                    </nav>
                </div>
                <span>
                    {user?.username} ({user?.role}){' '}
                    <button className="link" onClick={logout}>Logout</button>
                </span>
            </header>
            <main>{children}</main>
        </div>
    )
}