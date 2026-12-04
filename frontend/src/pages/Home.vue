<script setup lang="ts">
import {onMounted, ref} from "vue";
import {usePlay} from "@/composable/play.ts";

const canvas = ref<HTMLCanvasElement | null>(null);
const context = ref<CanvasRenderingContext2D | null>(null);

const play = usePlay();

onMounted(() => {
    if (!canvas.value) return;
    context.value = canvas.value.getContext('2d');

    if (!context.value) return;
    play.set(canvas.value, context.value);
    play.launch();
});
</script>

<template>
    <div class="relative w-screen h-screen">
<!--        <canvas ref="canvas" class="absolute w-full h-full"/>-->
    </div>
</template>