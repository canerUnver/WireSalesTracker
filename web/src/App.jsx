import { Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { useAuth, isManager } from './lib/auth.jsx';
import { AppShell } from './components/AppShell.jsx';
import { Loading } from './components/ui.jsx';
import Login from './pages/Login.jsx';
import ChangePassword from './pages/ChangePassword.jsx';
import Account from './pages/Account.jsx';
import Today from './pages/Today.jsx';
import Quotes from './pages/Quotes.jsx';
import QuoteFormPage from './pages/QuoteForm.jsx';
import QuoteDetail from './pages/QuoteDetail.jsx';
import Customers from './pages/Customers.jsx';
import CustomerDetail, { CustomerFormPage } from './pages/CustomerDetail.jsx';
import RepPage from './pages/RepPage.jsx';
import Approvals from './pages/Approvals.jsx';
import ReportsHub from './pages/reports/ReportsHub.jsx';
import Weekly from './pages/reports/Weekly.jsx';
import { Missed, Won } from './pages/reports/MissedWon.jsx';
import { Reps, Targets } from './pages/reports/TargetsReps.jsx';
import { FollowUpDiscipline, Pipeline, Reorder } from './pages/reports/Snapshots.jsx';
import Orders from './pages/reports/Orders.jsx';

/** Needs a session; forces /change-password while mustChangePassword; sends reps away from manager routes. */
export function RequireAuth({ children, managerOnly }) {
  const { status, user } = useAuth();
  const location = useLocation();
  if (status === 'loading') return <Loading rows={3} />;
  if (status !== 'authed') {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  }
  if (user.mustChangePassword && location.pathname !== '/change-password') return <Navigate to="/change-password" replace />;
  if (managerOnly && !isManager(user)) return <Navigate to="/today" replace />;
  return children;
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route path="/change-password" element={<RequireAuth><ChangePassword /></RequireAuth>} />
      <Route element={<RequireAuth><AppShell /></RequireAuth>}>
        <Route path="/today" element={<Today />} />
        <Route path="/quotes" element={<Quotes />} />
        <Route path="/quotes/new" element={<QuoteFormPage mode="new" />} />
        <Route path="/quotes/:id" element={<QuoteDetail />} />
        <Route path="/quotes/:id/edit" element={<QuoteFormPage mode="edit" />} />
        <Route path="/quotes/:id/revise" element={<QuoteFormPage mode="revise" />} />
        <Route path="/customers" element={<Customers />} />
        <Route path="/customers/new" element={<CustomerFormPage mode="new" />} />
        <Route path="/customers/:id" element={<CustomerDetail />} />
        <Route path="/customers/:id/edit" element={<CustomerFormPage mode="edit" />} />
        <Route path="/reports" element={<ReportsHub />} />
        <Route path="/reports/weekly" element={<Weekly />} />
        <Route path="/reports/missed" element={<Missed />} />
        <Route path="/reports/won" element={<Won />} />
        <Route path="/reports/targets" element={<Targets />} />
        <Route path="/reports/reps" element={<Reps />} />
        <Route path="/reports/pipeline" element={<Pipeline />} />
        <Route path="/reports/follow-up" element={<FollowUpDiscipline />} />
        <Route path="/reports/reorder" element={<Reorder />} />
        <Route path="/reports/orders" element={<Orders />} />
        <Route path="/reps/:repId" element={<RepPage />} />
        <Route path="/approvals" element={<RequireAuth managerOnly><Approvals /></RequireAuth>} />
        <Route path="/account" element={<Account />} />
      </Route>
      <Route path="*" element={<Navigate to="/today" replace />} />
    </Routes>
  );
}
