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
        }
    ]
});

router.beforeEach(async to => {
    const roles = to.meta.roles as string[] | undefined;
    const privateAnalysis = to.name === 'Home' && (typeof to.query.analysis === 'string' || to.query.upload === '1');
    const requiresAuth = to.meta.requiresAuth || privateAnalysis;
    if (!requiresAuth && !roles?.length) return true;

    const auth = useAuthStore();

    await auth.init();

    if (requiresAuth && !auth.authenticated) {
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
