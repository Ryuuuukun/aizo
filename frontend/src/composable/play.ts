import {ref, onUnmounted} from 'vue';

type Direction = -1 | 1;
type DirectionMode = 'both' | 'up' | 'down';

interface Petal {
    id: number;
    direction: Direction;
    radius: number;
    initialRadius: number;
    age: number;
}

export function usePlay() {
    const canvas = ref<HTMLCanvasElement | null>(null);
    const context = ref<CanvasRenderingContext2D | null>(null);

    const running = ref(false);

    const speed = ref(15);
    const maxPetals = ref(14);

    const startRadius = ref(20);
    const maxRadius = ref(900);

    const centerX = ref(0.5);
    const centerY = ref(0.5);

    const centerOffsetX = ref(0);
    const centerOffsetY = ref(0);

    const horizontalAxisRatio = ref(1.2);
    const verticalAxisMinRatio = ref(0.6);

    const directionMode = ref<DirectionMode>('both');

    const blur = ref(30);
    const grain = ref(0.1);

    let width = 0;
    let height = 0;
    let dpr = 1;

    let raf = 0;
    let previousFrame = 0;

    let spawnAccumulator = 0;
    let nextId = 0;

    let petals: Petal[] = [];

    let resizeObserver: ResizeObserver | null = null;
    let resizeTarget: HTMLElement | null = null;

    let waveCanvas: HTMLCanvasElement | null = null;
    let waveContext: CanvasRenderingContext2D | null = null;

    let noiseCanvas: HTMLCanvasElement | null = null;
    let noiseContext: CanvasRenderingContext2D | null = null;

    const gradientColors = ref<string[]>([
        '#93c5fd',
        '#a5b4fc',
        '#c4b5fd',
        '#d8b4fe',
        '#e9a8f5',
        '#f9a8d4'
    ]);

    function clamp(value: number, min: number, max: number) {
        return Math.max(min, Math.min(max, value));
    }

    function lerp(a: number, b: number, t: number) {
        return a + (b - a) * t;
    }

    function smoothstep(
        edge0: number,
        edge1: number,
        value: number,
    ) {
        const t = clamp(
            (value - edge0) / (edge1 - edge0),
            0,
            1,
        );

        return t * t * (3 - 2 * t);
    }

    function getDirections(): Direction[] {
        switch (directionMode.value) {
            case 'up':
                return [-1];
            case 'down':
                return [1];
            default:
                return [-1, 1];
        }
    }

    function getEmissionConfig() {
        const directions = getDirections();

        const requested = Math.max(
            directions.length,
            Math.floor(maxPetals.value),
        );

        const perDirection = Math.max(
            1,
            Math.floor(requested / directions.length),
        );

        return {
            directions,
            perDirection,
            total: perDirection * directions.length,
        };
    }

    function createLayers() {
        if (!waveCanvas) {
            waveCanvas = document.createElement('canvas');
            waveContext = waveCanvas.getContext('2d');
        }

        if (!noiseCanvas) {
            noiseCanvas = document.createElement('canvas');
            noiseContext = noiseCanvas.getContext('2d');
        }
    }

    function set(
        cnv: HTMLCanvasElement,
        ctx: CanvasRenderingContext2D,
        container: HTMLElement | null = cnv.parentElement,
    ) {
        canvas.value = cnv;
        context.value = ctx;

        resizeTarget = container ?? cnv;

        createLayers();
        resize();

        resizeObserver?.disconnect();

        resizeObserver = new ResizeObserver(resize);
        resizeObserver.observe(resizeTarget);
    }

    function resize() {
        const cnv = canvas.value;
        const ctx = context.value;

        if (!cnv || !ctx) return;

        const rect = (
            resizeTarget ?? cnv
        ).getBoundingClientRect();

        if (!rect.width || !rect.height) return;

        width = rect.width;
        height = rect.height;

        dpr = Math.min(window.devicePixelRatio || 1, 2);

        const pixelWidth = Math.round(width * dpr);
        const pixelHeight = Math.round(height * dpr);

        cnv.width = pixelWidth;
        cnv.height = pixelHeight;

        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        ctx.imageSmoothingEnabled = true;
        ctx.imageSmoothingQuality = 'high';

        if (waveCanvas && waveContext) {
            waveCanvas.width = pixelWidth;
            waveCanvas.height = pixelHeight;

            waveContext.setTransform(dpr, 0, 0, dpr, 0, 0);
            waveContext.imageSmoothingEnabled = true;
            waveContext.imageSmoothingQuality = 'high';
        }

        if (noiseCanvas && noiseContext) {
            noiseCanvas.width = Math.max(
                1,
                Math.round(pixelWidth * 0.8),
            );

            noiseCanvas.height = Math.max(
                1,
                Math.round(pixelHeight * 0.8),
            );

            createNoise();
        }

        drawFrame();
    }

    function emit() {
        const { directions, total } = getEmissionConfig();

        if (petals.length + directions.length > total) {
            return;
        }

        const radius = Math.max(1, startRadius.value);

        for (const direction of directions) {
            petals.push({
                id: nextId++,
                direction,
                radius,
                initialRadius: radius,
                age: 0,
            });
        }
    }

    function fillInitialPetals() {
        petals = [];

        const { directions, perDirection } =
            getEmissionConfig();

        const initial = Math.max(1, startRadius.value);

        const distance = Math.max(
            1,
            maxRadius.value - initial,
        );

        for (let i = 0; i < perDirection; i++) {
            const progress = (i + 0.5) / perDirection;

            const radius = initial + distance * progress;

            for (const direction of directions) {
                petals.push({
                    id: nextId++,
                    direction,
                    radius,
                    initialRadius: initial,
                    age: 0,
                });
            }
        }

        spawnAccumulator = 0;
    }

    function getEmissionInterval() {
        const velocity = Math.max(0, speed.value);

        if (velocity <= 0) return Infinity;

        const { perDirection } = getEmissionConfig();

        const distance = Math.max(
            1,
            maxRadius.value - startRadius.value,
        );

        const lifetime = distance / velocity;

        return (lifetime / perDirection) * 1000;
    }

    function updateEmitter(delta: number) {
        const delay = getEmissionInterval();

        if (!Number.isFinite(delay) || delay <= 0) return;

        spawnAccumulator += delta * 1000;

        while (spawnAccumulator >= delay) {
            spawnAccumulator -= delay;

            const previousCount = petals.length;

            emit();

            if (petals.length === previousCount) {
                break;
            }
        }
    }

    function updatePetals(delta: number) {
        const velocity = Math.max(0, speed.value);

        const limit = Math.max(
            startRadius.value + 1,
            maxRadius.value,
        );

        for (const petal of petals) {
            petal.radius += velocity * delta;
            petal.age += delta;
        }

        petals = petals.filter(
            petal => petal.radius < limit,
        );
    }

    function createPetalPath(
        ctx: CanvasRenderingContext2D,
        cx: number,
        cy: number,
        radius: number,
        horizontalRatio: number,
        verticalRatio: number,
        direction: Direction,
    ) {
        const rx = radius * horizontalRatio;
        const ry = radius * verticalRatio;

        const invRx2 = 1 / (horizontalRatio * horizontalRatio);
        const invRy2 = 1 / (verticalRatio * verticalRatio);

        const denominator = invRy2 - invRx2;

        const sinSquared = denominator > 0
            ? (invRy2 - 1) / denominator
            : 0;

        const sinTheta = Math.sqrt(
            clamp(sinSquared, 0, 1),
        );

        const theta = Math.asin(sinTheta);

        const phi = Math.atan2(
            Math.sin(theta) / horizontalRatio,
            Math.cos(theta) / verticalRatio,
        );

        const segments = 120;

        ctx.beginPath();

        for (let i = 0; i <= segments; i++) {
            const t = i / segments;
            const angle = -theta + t * theta * 2;

            const x = cx + radius * Math.sin(angle);
            const y = cy + direction * radius * Math.cos(angle);

            if (i === 0) {
                ctx.moveTo(x, y);
            } else {
                ctx.lineTo(x, y);
            }
        }

        for (let i = segments; i >= 0; i--) {
            const t = i / segments;
            const angle = -phi + t * phi * 2;

            const x = cx + rx * Math.sin(angle);
            const y = cy + direction * ry * Math.cos(angle);

            ctx.lineTo(x, y);
        }

        ctx.closePath();
    }

    function createPetalGradient(
        ctx: CanvasRenderingContext2D,
        cx: number,
        gradientCy: number,
        radius: number,
        horizontalRatio: number,
    ) {
        const gradientRadius = radius * horizontalRatio;

        const gradient = ctx.createRadialGradient(
            cx,
            gradientCy,
            0,
            cx,
            gradientCy,
            gradientRadius,
        );

        const colors = gradientColors.value;

        if (colors.length === 0) {
            gradient.addColorStop(0, '#000000');
            gradient.addColorStop(1, '#000000');
            return gradient;
        }

        if (colors.length === 1) {
            gradient.addColorStop(0, colors[0]);
            gradient.addColorStop(1, colors[0]);
            return gradient;
        }

        colors.forEach((color, index) => {
            const position = index / (colors.length - 1);

            gradient.addColorStop(position, color);
        });

        return gradient;
    }

    function drawPetal(petal: Petal) {
        const ctx = waveContext;
        if (!ctx) return;

        const radius = petal.radius;

        const initial = petal.initialRadius;

        const max = Math.max(
            initial + 1,
            maxRadius.value,
        );

        const progress = clamp(
            (radius - initial) / (max - initial),
            0,
            1,
        );

        const cx =
            width * centerX.value +
            centerOffsetX.value;

        const cy =
            height * centerY.value +
            centerOffsetY.value;

        const horizontalRatio = Math.max(
            1.001,
            horizontalAxisRatio.value,
        );

        const flattenProgress = smoothstep(
            0,
            1,
            progress,
        );

        const verticalRatio = lerp(
            1,
            clamp(verticalAxisMinRatio.value, 0.05, 0.999),
            flattenProgress,
        );

        const ellipseRy = radius * verticalRatio;

        const fadeIn = smoothstep(
            0,
            0.12,
            progress,
        );

        const fadeOut = 1 - smoothstep(
            0.9,
            1,
            progress,
        );

        const alpha = fadeIn * fadeOut;

        if (alpha <= 0.001) return;

        const gradientCenterY =
            cy + petal.direction * (radius + ellipseRy) / 2;

        const gradient = createPetalGradient(
            ctx,
            cx,
            gradientCenterY,
            radius,
            horizontalRatio,
        );

        ctx.save();

        ctx.globalAlpha = alpha;
        ctx.globalCompositeOperation = 'multiply';

        createPetalPath(
            ctx,
            cx,
            cy,
            radius,
            horizontalRatio,
            verticalRatio,
            petal.direction,
        );

        ctx.fillStyle = gradient;
        ctx.fill();

        ctx.restore();
    }

    function drawPetals() {
        const ctx = waveContext;
        if (!ctx) return;

        ctx.clearRect(0, 0, width, height);

        ctx.globalCompositeOperation = 'multiply';

        const ordered = [...petals].sort(
            (a, b) => b.radius - a.radius,
        );

        for (const petal of ordered) {
            drawPetal(petal);
        }

        ctx.globalCompositeOperation = 'source-over';
        ctx.globalAlpha = 1;
    }

    function createNoise() {
        const cnv = noiseCanvas;
        const ctx = noiseContext;

        if (!cnv || !ctx) return;

        const image = ctx.createImageData(
            cnv.width,
            cnv.height,
        );

        const data = image.data;

        for (let i = 0; i < data.length; i += 4) {
            const value = Math.random() * 255;

            data[i] = value;
            data[i + 1] = value;
            data[i + 2] = value;
            data[i + 3] = 255;
        }

        ctx.putImageData(image, 0, 0);
    }

    function drawNoise() {
        const ctx = context.value;
        const noise = noiseCanvas;

        if (!ctx || !noise || grain.value <= 0) return;

        ctx.save();

        ctx.globalCompositeOperation = 'soft-light';
        ctx.globalAlpha = clamp(grain.value, 0, 1);

        ctx.drawImage(
            noise,
            0,
            0,
            width,
            height,
        );

        ctx.restore();
    }

    function compositePetals() {
        const ctx = context.value;
        const source = waveCanvas;

        if (!ctx || !source) return;

        const amount = Math.max(0, blur.value);

        ctx.save();

        ctx.globalCompositeOperation = 'multiply';
        ctx.globalAlpha = 0.42;
        ctx.filter = `blur(${amount * 1.8}px)`;

        ctx.drawImage(source, 0, 0, width, height);

        ctx.restore();

        ctx.save();

        ctx.globalCompositeOperation = 'multiply';
        ctx.globalAlpha = 0.55;
        ctx.filter = `blur(${amount}px)`;

        ctx.drawImage(source, 0, 0, width, height);

        ctx.restore();

        ctx.save();

        ctx.globalCompositeOperation = 'multiply';
        ctx.globalAlpha = 0.38;
        ctx.filter = `blur(${amount * 0.65}px)`;

        ctx.drawImage(source, 0, 0, width, height);

        ctx.restore();
    }

    function render(timestamp: number) {
        if (!running.value) return;

        const ctx = context.value;
        if (!ctx || !waveContext || !width || !height) {
            raf = requestAnimationFrame(render);
            return;
        }

        const delta = previousFrame
            ? Math.min((timestamp - previousFrame) / 1000, 0.05)
            : 0;

        previousFrame = timestamp;

        updatePetals(delta);
        updateEmitter(delta);

        drawFrame();

        raf = requestAnimationFrame(render);
    }

    function drawFrame() {
        const ctx = context.value;
        if (!ctx || !waveContext || !width || !height) return;

        drawPetals();

        ctx.clearRect(0, 0, width, height);
        ctx.fillStyle = '#f8fafc';
        ctx.fillRect(0, 0, width, height);

        compositePetals();
        drawNoise();
    }

    function launch() {
        if (running.value || !context.value) return;

        running.value = true;
        previousFrame = 0;
        spawnAccumulator = 0;
        nextId = 0;

        fillInitialPetals();
        drawFrame();

        raf = requestAnimationFrame(render);
    }

    function stop() {
        running.value = false;

        cancelAnimationFrame(raf);

        previousFrame = 0;
    }

    function reset() {
        petals = [];
        spawnAccumulator = 0;
        nextId = 0;

        if (waveContext) {
            waveContext.clearRect(0, 0, width, height);
        }

        if (context.value) {
            context.value.clearRect(0, 0, width, height);
        }
    }

    onUnmounted(() => {
        stop();

        resizeObserver?.disconnect();
        resizeObserver = null;

        petals = [];

        waveCanvas = null;
        waveContext = null;

        noiseCanvas = null;
        noiseContext = null;
    });

    return {
        canvas,
        context,
        running,

        speed,
        maxPetals,
        startRadius,
        maxRadius,

        centerX,
        centerY,
        centerOffsetX,
        centerOffsetY,

        horizontalAxisRatio,
        verticalAxisMinRatio,
        directionMode,

        blur,
        grain,

        set,
        resize,
        launch,
        stop,
        reset,
    };
}