import { Link, Navigate, Route, Routes, useNavigate } from 'react-router'
import { signOut } from './auth/session.ts'
import { useSession } from './auth/useSession.ts'
import { Avatar } from './components/Avatar.tsx'
import { BrandMark } from './components/Icon.tsx'
import { Menu } from './components/Menu.tsx'
import HouseholdPage from './pages/HouseholdPage.tsx'
import HouseholdsPage from './pages/HouseholdsPage.tsx'
import JoinInvitePage from './pages/JoinInvitePage.tsx'
import ListPage from './pages/ListPage.tsx'
import LoginPage from './pages/LoginPage.tsx'

export default function App() {
  const session = useSession()
  const navigate = useNavigate()

  // Signed out (or the session expired): sign in right here, then carry on at the same URL.
  if (!session) return <LoginPage />

  const { user } = session

  return (
    <div className="app">
      <header className="app-header">
        <Link className="brand" to="/">
          <BrandMark size={32} />
          Shopping List
        </Link>
        <Menu
          label="Account"
          triggerClassName="account-trigger"
          trigger={<Avatar name={user.name} seed={user.id} />}
          header={
            <>
              <strong>{user.name}</strong>
              {user.email && <span className="muted">{user.email}</span>}
            </>
          }
          footer={`Version ${import.meta.env.VITE_APP_VERSION}`}
          items={[
            {
              label: 'Sign out',
              icon: 'logout',
              onSelect: () => {
                signOut()
                navigate('/', { replace: true })
              },
            },
          ]}
        />
      </header>
      <main>
        <Routes>
          <Route path="/" element={<HouseholdsPage />} />
          <Route path="/households/:householdId" element={<HouseholdPage />} />
          <Route path="/lists/:listId" element={<ListPage />} />
          <Route path="/invite/:token" element={<JoinInvitePage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
    </div>
  )
}
