// 2.5D view: the rendered terrain as a height field, with player paths at their real height.
import * as THREE from './vendor/three-bundle.js';

const NO_HEIGHT = -32768;
const TILE = 256;
const MAX_MESH_SEGMENTS = 256;

function decodeHeights(buffer) {
	const view = new DataView(buffer);
	const out = new Int16Array(TILE * TILE);
	for (let i = 0; i < out.length; i++) {
		out[i] = view.getInt16(i * 2, true);
	}
	return out;
}

function dotTexture(color, live) {
	const size = 64;
	const canvas = document.createElement('canvas');
	canvas.width = canvas.height = size;
	const ctx = canvas.getContext('2d');
	ctx.beginPath();
	ctx.arc(size / 2, size / 2, size / 2 - 4, 0, Math.PI * 2);
	ctx.fillStyle = 'rgba(0,0,0,0.45)';
	ctx.fill();
	ctx.beginPath();
	ctx.arc(size / 2, size / 2, size / 2 - 8, 0, Math.PI * 2);
	ctx.fillStyle = color;
	ctx.fill();
	ctx.lineWidth = live ? 7 : 5;
	ctx.strokeStyle = '#fff';
	ctx.stroke();
	const texture = new THREE.CanvasTexture(canvas);
	texture.colorSpace = THREE.SRGBColorSpace;
	return texture;
}

function labelTexture(text) {
	const scale = 2;
	const canvas = document.createElement('canvas');
	const ctx = canvas.getContext('2d');
	const font = `600 ${13 * scale}px system-ui, sans-serif`;
	ctx.font = font;
	const width = Math.ceil(ctx.measureText(text).width) + 16 * scale;
	const height = 22 * scale;
	canvas.width = width;
	canvas.height = height;
	ctx.font = font;
	ctx.fillStyle = 'rgba(13,17,23,0.85)';
	ctx.beginPath();
	ctx.roundRect(0, 0, width, height, 6 * scale);
	ctx.fill();
	ctx.fillStyle = '#e6edf3';
	ctx.textBaseline = 'middle';
	ctx.fillText(text, 8 * scale, height / 2 + scale);
	const texture = new THREE.CanvasTexture(canvas);
	texture.colorSpace = THREE.SRGBColorSpace;
	return { texture, aspect: width / height };
}

function disposeTree(object) {
	object.traverse((child) => {
		child.geometry?.dispose();
		const materials = Array.isArray(child.material) ? child.material : child.material ? [child.material] : [];
		for (const material of materials) {
			material.map?.dispose();
			material.dispose();
		}
	});
}

export class View3D {
	static supported() {
		try {
			const canvas = document.createElement('canvas');
			return !!(canvas.getContext('webgl2') || canvas.getContext('webgl'));
		} catch (e) {
			return false;
		}
	}

	constructor(container, api) {
		this.container = container;
		this.api = api;
		this.cache = new Map();
		this.loadToken = 0;
		this.exaggeration = 1.5;
		this.area = null;
		this.colorCache = new Map();
		this.visible = false;

		this.renderer = new THREE.WebGLRenderer({ antialias: true });
		this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
		this.renderer.domElement.style.display = 'block';
		container.appendChild(this.renderer.domElement);

		this.scene = new THREE.Scene();
		this.scene.background = new THREE.Color('#0b0f15');
		this.scene.fog = new THREE.Fog('#0b0f15', 1000, 4000);
		this.camera = new THREE.PerspectiveCamera(45, 1, 1, 30000);
		this.camera.position.set(0, 600, 800);

		this.scene.add(new THREE.HemisphereLight(0xffffff, 0x6b7280, 1.9));
		this.sun = new THREE.DirectionalLight(0xffffff, 1.6);
		this.sun.position.set(-0.6, 1, -0.4);
		this.scene.add(this.sun);

		// Terrain and paths live in a group that is stretched vertically by the height slider.
		this.world = new THREE.Group();
		this.scene.add(this.world);
		this.tracks = new THREE.Group();
		this.world.add(this.tracks);
		this.heads = new THREE.Group();
		this.scene.add(this.heads);

		this.controls = new THREE.OrbitControls(this.camera, this.renderer.domElement);
		this.controls.enableDamping = true;
		this.controls.dampingFactor = 0.08;
		this.controls.maxPolarAngle = Math.PI * 0.47;
		this.controls.minDistance = 20;
		this.controls.screenSpacePanning = false;

		this.raycaster = new THREE.Raycaster();
		this.pointer = new THREE.Vector2();
		this.hoverFrame = 0;
		this.lastPointer = null;

		const canvas = this.renderer.domElement;
		canvas.addEventListener('pointermove', (e) => {
			this.lastPointer = e;
			if (!this.hoverFrame) {
				this.hoverFrame = requestAnimationFrame(() => this.updateHover());
			}
		});
		canvas.addEventListener('pointerleave', () => {
			this.lastPointer = null;
			this.api.onHover(null);
			this.api.onCoords?.(null);
		});
		let downAt = null;
		canvas.addEventListener('pointerdown', (e) => (downAt = [e.clientX, e.clientY]));
		canvas.addEventListener('click', (e) => {
			if (!downAt || Math.hypot(e.clientX - downAt[0], e.clientY - downAt[1]) > 4) {
				return;
			}
			const hit = this.pick(e);
			if (hit?.player) {
				this.api.onPick(hit);
			}
		});
		canvas.addEventListener('dblclick', (e) => {
			const ground = this.groundAt(e);
			if (ground) {
				this.api.onRecenter(ground.x, ground.z);
			}
		});

		new ResizeObserver(() => this.resize()).observe(container);
		this.resize();
	}

	resize() {
		const w = this.container.clientWidth || 1;
		const h = this.container.clientHeight || 1;
		this.renderer.setSize(w, h, false);
		this.renderer.domElement.style.width = w + 'px';
		this.renderer.domElement.style.height = h + 'px';
		this.camera.aspect = w / h;
		this.camera.updateProjectionMatrix();
	}

	show() {
		this.visible = true;
		this.resize();
		this.renderer.setAnimationLoop(() => {
			this.controls.update();
			this.renderer.render(this.scene, this.camera);
		});
	}

	hide() {
		this.visible = false;
		this.renderer.setAnimationLoop(null);
		this.api.onHover(null);
	}

	clearCache() {
		this.cache.clear();
	}

	setExaggeration(value) {
		this.exaggeration = value;
		this.world.scale.y = value;
		if (this.area) {
			const target = this.controls.target;
			target.y = this.area.centerHeight * value;
		}
		this.setHeads(this.lastHeads || []);
	}

	async fetchTile(world, s, x, z) {
		const key = `${world}/${s}/${x}/${z}`;
		if (this.cache.has(key)) {
			return this.cache.get(key);
		}
		const base = `${encodeURIComponent(world)}/${s}/${x}/${z}`;
		const [image, heights] = await Promise.all([
			fetch(`api/tiles/${base}.png`)
				.then((r) => (r.status === 200 ? r.blob() : null))
				.then((blob) => (blob && blob.size ? createImageBitmap(blob) : null))
				.catch(() => null),
			fetch(`api/heights/${base}.bin`)
				.then((r) => (r.status === 200 ? r.arrayBuffer() : null))
				.then((buffer) => (buffer && buffer.byteLength === TILE * TILE * 2 ? decodeHeights(buffer) : null))
				.catch(() => null),
		]);
		const tile = { image, heights };
		if (image && heights) {
			this.cache.set(key, tile);
			if (this.cache.size > 120) {
				this.cache.delete(this.cache.keys().next().value);
			}
		}
		return tile;
	}

	/** Loads the terrain of a square area around (cx, cz) and builds the mesh. */
	async loadArea(world, cx, cz, size, info) {
		const token = ++this.loadToken;
		this.api.onLoading(true);
		let s = 0;
		while (size / (1 << s) > 1024 && s < 6) {
			s++;
		}
		const bpp = 1 << s;
		const px = Math.round(size / bpp);
		const span = TILE * bpp;
		const x0 = Math.round(cx - size / 2);
		const z0 = Math.round(cz - size / 2);
		const tx0 = Math.floor(x0 / span);
		const tz0 = Math.floor(z0 / span);
		const tx1 = Math.floor((x0 + size - 1) / span);
		const tz1 = Math.floor((z0 + size - 1) / span);

		const jobs = [];
		for (let tz = tz0; tz <= tz1; tz++) {
			for (let tx = tx0; tx <= tx1; tx++) {
				jobs.push(this.fetchTile(world, s, tx, tz).then((tile) => ({ tx, tz, tile })));
			}
		}
		const tiles = await Promise.all(jobs);
		if (token !== this.loadToken) {
			return;
		}

		const canvas = document.createElement('canvas');
		canvas.width = canvas.height = px;
		const ctx = canvas.getContext('2d');
		const heights = new Int16Array(px * px).fill(NO_HEIGHT);
		for (const { tx, tz, tile } of tiles) {
			// Pixel position of this tile inside the area.
			const ox = Math.round((tx * span - x0) / bpp);
			const oz = Math.round((tz * span - z0) / bpp);
			if (tile.image) {
				ctx.drawImage(tile.image, ox, oz);
			}
			if (tile.heights) {
				for (let row = Math.max(0, -oz); row < TILE && oz + row < px; row++) {
					for (let col = Math.max(0, -ox); col < TILE && ox + col < px; col++) {
						heights[(oz + row) * px + ox + col] = tile.heights[row * TILE + col];
					}
				}
			}
		}

		let min = Infinity;
		let max = -Infinity;
		for (const h of heights) {
			if (h !== NO_HEIGHT) {
				min = Math.min(min, h);
				max = Math.max(max, h);
			}
		}
		const empty = !isFinite(min);
		if (empty) {
			min = max = info?.seaLevel ?? 63;
		}
		const baseY = min;
		const fill = min - 1;
		const segments = Math.min(MAX_MESH_SEGMENTS, px);
		const geometry = new THREE.PlaneGeometry(size, size, segments, segments);
		geometry.rotateX(-Math.PI / 2);
		const position = geometry.attributes.position;
		for (let iy = 0; iy <= segments; iy++) {
			const row = Math.min(px - 1, Math.round((iy / segments) * px));
			for (let ix = 0; ix <= segments; ix++) {
				const col = Math.min(px - 1, Math.round((ix / segments) * px));
				const h = heights[row * px + col];
				position.setY(iy * (segments + 1) + ix, (h === NO_HEIGHT ? fill : h + 1) - baseY);
			}
		}
		geometry.computeVertexNormals();
		const texture = new THREE.CanvasTexture(canvas);
		texture.colorSpace = THREE.SRGBColorSpace;
		texture.magFilter = THREE.NearestFilter;
		texture.anisotropy = this.renderer.capabilities.getMaxAnisotropy();
		const material = new THREE.MeshLambertMaterial({ map: texture, alphaTest: 0.5, side: THREE.DoubleSide });
		const mesh = new THREE.Mesh(geometry, material);

		if (this.terrain) {
			this.world.remove(this.terrain);
			disposeTree(this.terrain);
		}
		if (this.grid) {
			this.world.remove(this.grid);
			disposeTree(this.grid);
		}
		this.terrain = mesh;
		this.world.add(mesh);
		this.grid = this.makeGrid(size, fill - baseY - 0.5);
		this.world.add(this.grid);

		const centerHeight = this.sampleHeight(heights, px, px / 2, px / 2, fill);
		const previous = this.area;
		this.area = { world, cx, cz, size, x0, z0, px, bpp, heights, baseY, fill, centerHeight: centerHeight + 1 - baseY, empty };

		// Keep the camera angle when only the center moved; otherwise start from an overview.
		const target = new THREE.Vector3(0, this.area.centerHeight * this.exaggeration, 0);
		if (previous && previous.size === size && previous.world === world) {
			const offset = this.camera.position.clone().sub(this.controls.target);
			this.controls.target.copy(target);
			this.camera.position.copy(target).add(offset);
		} else {
			this.controls.target.copy(target);
			this.camera.position.set(target.x - size * 0.15, target.y + size * 0.55, target.z + size * 0.7);
		}
		this.controls.maxDistance = size * 3;
		this.scene.fog.near = size * 0.9;
		this.scene.fog.far = size * 3.2;
		this.camera.far = size * 6;
		this.camera.updateProjectionMatrix();
		this.api.onLoading(false);
		if (empty) {
			this.api.onEmpty?.();
		}
		if (this.lastTracks) {
			this.setTracks(this.lastTracks, this.lastColorOf);
		}
		this.setHeads(this.lastHeads || []);
	}

	/** A faint grid under the terrain, so paths still have a reference where nothing is rendered. */
	makeGrid(size, y) {
		const lines = 16;
		const step = size / lines;
		const half = size / 2;
		const positions = [];
		for (let i = 0; i <= lines; i++) {
			const p = -half + i * step;
			positions.push(p, y, -half, p, y, half, -half, y, p, half, y, p);
		}
		const geometry = new THREE.BufferGeometry();
		geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
		return new THREE.LineSegments(geometry, new THREE.LineBasicMaterial({ color: '#5eead4', transparent: true, opacity: 0.12 }));
	}

	sampleHeight(heights, px, col, row, fallback) {
		const c = Math.max(0, Math.min(px - 1, Math.floor(col)));
		const r = Math.max(0, Math.min(px - 1, Math.floor(row)));
		const h = heights[r * px + c];
		return h === NO_HEIGHT ? fallback : h;
	}

	/** Ground height (Y of the top block) at a block position, if it is inside the area. */
	groundY(bx, bz) {
		const a = this.area;
		if (!a) {
			return null;
		}
		const col = (bx - a.x0) / a.bpp;
		const row = (bz - a.z0) / a.bpp;
		if (col < 0 || row < 0 || col >= a.px || row >= a.px) {
			return null;
		}
		const h = a.heights[Math.floor(row) * a.px + Math.floor(col)];
		return h === NO_HEIGHT ? null : h;
	}

	color(css) {
		let color = this.colorCache.get(css);
		if (!color) {
			color = new THREE.Color().setStyle(css, THREE.SRGBColorSpace);
			this.colorCache.set(css, color);
		}
		return color;
	}

	/** Draws the paths: entries are {player, lo, hi, selected, dim}. */
	setTracks(entries, colorOf) {
		this.lastTracks = entries;
		this.lastColorOf = colorOf;
		for (const child of [...this.tracks.children]) {
			this.tracks.remove(child);
			disposeTree(child);
		}
		const a = this.area;
		if (!a) {
			return;
		}
		const half = a.size / 2;
		const pointSize = a.size <= 1024 ? 5 : 4;
		for (const { player, lo, hi, selected, dim } of entries) {
			const inside = (i) => Math.abs(player.x[i] + 0.5 - a.cx) <= half && Math.abs(player.z[i] + 0.5 - a.cz) <= half;
			const linePositions = [];
			const lineColors = [];
			const pointPositions = [];
			const pointColors = [];
			const indices = [];
			for (let i = lo; i < hi; i++) {
				if (!inside(i)) {
					continue;
				}
				const x = player.x[i] + 0.5 - a.cx;
				const y = player.y[i] + 0.2 - a.baseY;
				const z = player.z[i] + 0.5 - a.cz;
				const c = this.color(colorOf(player, i));
				pointPositions.push(x, y, z);
				pointColors.push(c.r, c.g, c.b);
				indices.push(i);
				if (i > lo && !player.breaks[i] && inside(i - 1)) {
					const p = this.color(colorOf(player, i - 1));
					linePositions.push(player.x[i - 1] + 0.5 - a.cx, player.y[i - 1] + 0.2 - a.baseY, player.z[i - 1] + 0.5 - a.cz, x, y, z);
					lineColors.push(p.r, p.g, p.b, c.r, c.g, c.b);
				}
			}
			if (!indices.length) {
				continue;
			}
			const opacity = dim ? 0.22 : 1;
			if (linePositions.length) {
				const geometry = new THREE.BufferGeometry();
				geometry.setAttribute('position', new THREE.Float32BufferAttribute(linePositions, 3));
				geometry.setAttribute('color', new THREE.Float32BufferAttribute(lineColors, 3));
				const lines = new THREE.LineSegments(geometry, new THREE.LineBasicMaterial({
					vertexColors: true, transparent: dim, opacity, depthTest: true,
				}));
				this.tracks.add(lines);
			}
			const geometry = new THREE.BufferGeometry();
			geometry.setAttribute('position', new THREE.Float32BufferAttribute(pointPositions, 3));
			geometry.setAttribute('color', new THREE.Float32BufferAttribute(pointColors, 3));
			const points = new THREE.Points(geometry, new THREE.PointsMaterial({
				size: selected ? pointSize + 2 : pointSize, sizeAttenuation: false, vertexColors: true, transparent: dim, opacity,
			}));
			points.userData = { player, indices };
			this.tracks.add(points);
		}
	}

	/** Players at the current time (live, or replay positions): a dot, a name and a line down to the ground. */
	setHeads(heads) {
		this.lastHeads = heads;
		for (const child of [...this.heads.children]) {
			this.heads.remove(child);
			disposeTree(child);
		}
		const a = this.area;
		if (!a) {
			return;
		}
		const half = a.size / 2;
		const ex = this.exaggeration;
		for (const head of heads) {
			if (Math.abs(head.x - a.cx) > half || Math.abs(head.z - a.cz) > half) {
				continue;
			}
			const x = head.x - a.cx;
			const z = head.z - a.cz;
			const y = (head.y + 0.9 - a.baseY) * ex;
			const dot = new THREE.Sprite(new THREE.SpriteMaterial({ map: dotTexture(head.color, head.live), sizeAttenuation: false, depthTest: false }));
			dot.scale.set(0.032, 0.032, 1);
			dot.position.set(x, y, z);
			dot.renderOrder = 10;
			dot.userData = { head };
			this.heads.add(dot);

			const label = labelTexture(head.name);
			const sprite = new THREE.Sprite(new THREE.SpriteMaterial({ map: label.texture, sizeAttenuation: false, depthTest: false }));
			sprite.center.set(-0.12, 0.5);
			sprite.scale.set(0.026 * label.aspect, 0.026, 1);
			sprite.position.set(x, y, z);
			sprite.renderOrder = 11;
			this.heads.add(sprite);

			// A line down to the ground shows how high above (or deep below) the surface the player is.
			const ground = this.groundY(Math.floor(head.x), Math.floor(head.z));
			if (ground != null) {
				const groundY = (ground + 1 - a.baseY) * ex;
				const geometry = new THREE.BufferGeometry();
				geometry.setAttribute('position', new THREE.Float32BufferAttribute([x, y, z, x, groundY, z], 3));
				const line = new THREE.Line(geometry, new THREE.LineBasicMaterial({
					color: head.y + 0.5 < ground ? '#f87171' : '#ffffff', transparent: true, opacity: 0.7, depthTest: false,
				}));
				line.renderOrder = 9;
				this.heads.add(line);
			}
		}
	}

	setPointer(event) {
		const rect = this.renderer.domElement.getBoundingClientRect();
		this.pointer.set(((event.clientX - rect.left) / rect.width) * 2 - 1, -((event.clientY - rect.top) / rect.height) * 2 + 1);
		this.raycaster.setFromCamera(this.pointer, this.camera);
	}

	pick(event) {
		this.setPointer(event);
		const heads = this.raycaster.intersectObjects(this.heads.children.filter((c) => c.userData.head), false);
		if (heads.length) {
			const head = heads[0].object.userData.head;
			return {
				html: `<b>${head.name.replace(/[&<>]/g, '')}</b>${head.live ? ' <span class="muted">online now</span>' : ''}
					<div class="mono">X ${Math.floor(head.x)} &nbsp;Y ${Math.floor(head.y)} &nbsp;Z ${Math.floor(head.z)}</div>`,
			};
		}
		const distance = this.camera.position.distanceTo(this.controls.target);
		this.raycaster.params.Points.threshold = Math.max(1, distance / 140);
		const hits = this.raycaster.intersectObjects(this.tracks.children.filter((c) => c.isPoints), false);
		if (hits.length) {
			const hit = hits[0];
			const { player, indices } = hit.object.userData;
			return { player, index: indices[hit.index] };
		}
		return null;
	}

	groundAt(event) {
		if (!this.terrain || !this.area) {
			return null;
		}
		this.setPointer(event);
		const hit = this.raycaster.intersectObject(this.terrain, false)[0];
		if (!hit) {
			return null;
		}
		const x = Math.floor(hit.point.x + this.area.cx);
		const z = Math.floor(hit.point.z + this.area.cz);
		return { x, z, y: this.groundY(x, z) };
	}

	updateHover() {
		this.hoverFrame = 0;
		const event = this.lastPointer;
		if (!event || !this.visible) {
			return;
		}
		const hit = this.pick(event);
		this.api.onHover(hit, event);
		this.renderer.domElement.style.cursor = hit?.player ? 'pointer' : '';
		const ground = this.groundAt(event);
		this.api.onCoords?.(ground ? ground.x : null, ground?.y ?? null, ground ? ground.z : null);
	}
}
