<script setup lang="ts">
import {useAuthStore} from "@/store/auth.ts";

const auth = useAuthStore();
</script>

<template>
    Profile
    <p>{{ auth.user?.id }}</p>
    <p>{{ auth.user?.username }}</p>
    <p>{{ auth.user?.email }}</p>
    <p>{{ auth.user?.name }}</p>
</template>
