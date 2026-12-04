<script setup lang="ts">
import {DropdownMenu, DropdownMenuTrigger, DropdownMenuContent} from "@/components/ui/dropdown-menu";

import {useAuthStore} from "@/store/auth.ts";

const auth = useAuthStore();
</script>

<template>
    <DropdownMenu>
        <DropdownMenuTrigger class="w-full">
            <div class="flex gap-2 p-1 items-center rounded-lg w-full hover:bg-muted/50">
                <div class="shrink-0 w-10 h-10 rounded-full bg-muted">

                </div>
                <div class="w-full text-start">
                    <p class="font-medium text-md">{{ auth.user?.username }}</p>
                    <p class="font-normal text-sm text-muted-foreground">{{ auth.user?.name }}</p>
                </div>
            </div>
        </DropdownMenuTrigger>
        <DropdownMenuContent>
            content
        </DropdownMenuContent>
    </DropdownMenu>
</template>