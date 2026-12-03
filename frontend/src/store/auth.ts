import { defineStore } from 'pinia';
import {computed, ref} from "vue";
import {keycloak} from "@/auth/keycloak.ts";

export const useAuthStore = defineStore('auth', () => {
    const initialized = ref(false)
    const authenticated = ref(false)

    let initPromise: Promise<boolean> | null = null

    const user = computed(() => {
        if (!keycloak.tokenParsed) return null

        return {
            id: keycloak.tokenParsed.sub,
            username: keycloak.tokenParsed.preferred_username,
            email: keycloak.tokenParsed.email,
            name: keycloak.tokenParsed.name
        }
    })

    async function init(): Promise<boolean> {
        if (initPromise) return initPromise

        initPromise = keycloak.init({
            onLoad: 'check-sso',
            pkceMethod: 'S256',
            checkLoginIframe: false
        }).then(result => {
            authenticated.value = result
            initialized.value = true
            return result
        }).catch(error => {
            initPromise = null
            initialized.value = true
            throw error
        })

        return initPromise
    }

    async function login(redirectPath?: string) {
        await init()

        await keycloak.login({
            redirectUri: redirectPath
                ? window.location.origin + redirectPath
                : window.location.origin
        })
    }

    async function logout() {
        await keycloak.logout({
            redirectUri: window.location.origin
        })
    }

    async function getAccessToken(): Promise<string | null> {
        await init()

        if (!authenticated.value) return null

        try {
            await keycloak.updateToken(30)
            authenticated.value = true

            return keycloak.token ?? null
        } catch {
            authenticated.value = false
            return null
        }
    }

    function hasRealmRole(role: string): boolean {
        return keycloak.hasRealmRole(role)
    }

    return {
        initialized,
        authenticated,
        user,
        init,
        login,
        logout,
        getAccessToken,
        hasRealmRole
    }
});