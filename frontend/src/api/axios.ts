import axios from "axios";
import {useAuthStore} from "@/store/auth.ts";

const client = axios.create({
    baseURL: 'http://localhost:8080',
    headers: {
        'Content-Type': 'application/json',
    }
});


client.interceptors.request.use(async config => {
    const auth = useAuthStore();
    const token = await auth.getAccessToken();

    if (token) {
        config.headers.Authorization = `Bearer ${token}`;
    }

    return config;
});

export default client;