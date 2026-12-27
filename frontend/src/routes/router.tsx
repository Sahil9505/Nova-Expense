import { createBrowserRouter } from 'react-router-dom';
import { ProtectedRoute } from '@/components/auth/ProtectedRoute';
import { AppLayout } from '@/components/layout/AppLayout';
import { ScreenLoader } from '@/components/auth/ScreenLoader';
import { useAuth } from '@/context/AuthProvider';
import { Dashboard } from '@/pages/Dashboard';
import { PublicHome } from '@/pages/PublicHome';
import { Accounts } from '@/pages/Accounts';
import { Categories } from '@/pages/Categories';
import { Budgets } from '@/pages/Budgets';
import { Goals } from '@/pages/Goals';
import { Transactions } from '@/pages/Transactions';
import { TransactionFormPage } from '@/pages/TransactionFormPage';
import { Analytics } from '@/pages/Analytics';
import { Receipts } from '@/pages/Receipts';
import { ReceiptReviewPage } from '@/pages/ReceiptReviewPage';
import { Copilot } from '@/pages/Copilot';
import { Login } from '@/pages/Login';
import { Register } from '@/pages/Register';
import { ForgotPassword } from '@/pages/ForgotPassword';
import { Profile } from '@/pages/Profile';
import { NotFound } from '@/pages/NotFound';

function RootGate() {
  const { status } = useAuth();
  if (status === 'loading') return <ScreenLoader />;
  if (status === 'unauthenticated') return <PublicHome />;
  return <AppLayout />;
}

export const router = createBrowserRouter([
  { path: '/login', element: <Login /> },
  { path: '/register', element: <Register /> },
  { path: '/forgot-password', element: <ForgotPassword /> },
  {
    path: '/',
    element: <RootGate />,
    children: [{ index: true, element: <Dashboard /> }],
  },
  {
    element: <ProtectedRoute />,
    children: [
      { path: '/accounts', element: <Accounts /> },
      { path: '/categories', element: <Categories /> },
      { path: '/budgets', element: <Budgets /> },
      { path: '/goals', element: <Goals /> },
      { path: '/transactions', element: <Transactions /> },
      { path: '/transactions/new', element: <TransactionFormPage /> },
      { path: '/transactions/:id/edit', element: <TransactionFormPage /> },
      { path: '/receipts', element: <Receipts /> },
      { path: '/receipts/:id', element: <ReceiptReviewPage /> },
      { path: '/analytics', element: <Analytics /> },
      { path: '/copilot', element: <Copilot /> },
      { path: '/settings/profile', element: <Profile /> },
      { path: '*', element: <NotFound /> },
    ],
  },
]);
