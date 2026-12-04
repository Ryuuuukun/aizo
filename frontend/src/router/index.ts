import {createRouter, createWebHistory} from 'vue-router';
import {useAuthStore} from "@/store/auth.ts";

const router = createRouter({
    history: createWebHistory(),
    routes: [
        {
            path: '/',
            name: 'Home',
            component: () => import('@/pages/Home.vue'),
            meta: {
                requiresAuth: false,
            }
        },
        {
            path: '/profile',
            name: 'Profile',
            component: () => import('@/pages/Profile.vue'),
            meta: {
                requiresAuth: true,
            }
        },
        {
            path: '/dashboard',
            name: 'Dashboard',
            component: () => import('@/pages/Dashboard.vue'),
            meta: {
                requiresAuth: true,
            }
        }
    ]
});

router.beforeEach(async to => {
    const roles = to.meta.roles as string[] | undefined;
    if (!to.meta.requiresAuth && !roles?.length) return true;

    const auth = useAuthStore();

    await auth.init();

    if (to.meta.requiresAuth && !auth.authenticated) {
        await auth.login(to.fullPath);
        return false;
    }

    if (roles?.length) {
        const hasRole = roles.some(role => auth.hasRealmRole(role));
        if (!hasRole) {
            return { name: 'Home' };
        }
    }

    return true;
});

export default router;
