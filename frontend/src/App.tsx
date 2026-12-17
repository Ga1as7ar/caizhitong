import { lazy, Suspense } from 'react';
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router-dom';
import { Spin } from 'antd';
import AppLayout from '@/layouts/AppLayout';
import RequireAuth from '@/components/RequireAuth';
import { appRoutes, flattenRoutes } from '@/routes';
import NotFound from '@/pages/common/NotFound';

const LoginPage = lazy(() => import('@/pages/auth/LoginPage'));

const pageRoutes = flattenRoutes(appRoutes);
const home = pageRoutes.find((r) => r.path === '/dashboard') ? '/dashboard' : pageRoutes[0]?.path ?? '/';

const router = createBrowserRouter([
  {
    path: '/login',
    element: (
      <Suspense fallback={<Spin />}>
        <LoginPage />
      </Suspense>
    ),
  },
  {
    path: '/',
    element: (
      <RequireAuth>
        <AppLayout />
      </RequireAuth>
    ),
    children: [
      { index: true, element: <Navigate to={home} replace /> },
      ...pageRoutes.map((r) => {
        const C = r.component!;
        return {
          path: r.path.replace(/^\//, ''),
          element: (
            <RequireAuth roles={r.roles}>
              <C />
            </RequireAuth>
          ),
        };
      }),
      { path: '*', element: <NotFound /> },
    ],
  },
]);

export default function App() {
  return <RouterProvider router={router} />;
}
