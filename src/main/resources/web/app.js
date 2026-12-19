// CordLog web map: 2D terrain map with player tracks, plus a 2.5D terrain view.
import { View3D } from './view3d.js';

const $ = (id) => document.getElementById(id);
const L = window.L;

// ---------------------------------------------------------------- helpers

const PALETTE = ['#5eead4', '#f472b6', '#fbbf24', '#60a5fa', '#a78bfa', '#fb923c', '#4ade80', '#f87171',
	'#22d3ee', '#e879f9', '#facc15', '#93c5fd', '#fca5a5', '#86efac', '#c4b5fd', '#fdba74'];
const HEIGHT_STOPS = [[48, 18, 59], [70, 107, 227], [40, 187, 236], [49, 241, 153], [164, 252, 60],
	[237, 208, 58], [251, 128, 34], [208, 46, 6], [122, 4, 3]];
const TIME_STOPS = [[68, 1, 84], [59, 82, 139], [33, 145, 140], [94, 201, 98], [253, 231, 37]];
const BUCKETS = 48;

function gradient(stops, steps) {
	const out = [];
	for (let i = 0; i < steps; i++) {
		const f = (i / (steps - 1)) * (stops.length - 1);
		const a = stops[Math.floor(f)];
		const b = stops[Math.min(stops.length - 1, Math.floor(f) + 1)];
		const t = f - Math.floor(f);
		out.push(`rgb(${Math.round(a[0] + (b[0] - a[0]) * t)},${Math.round(a[1] + (b[1] - a[1]) * t)},${Math.round(a[2] + (b[2] - a[2]) * t)})`);
	}
	return out;
}

const HEIGHT_COLORS = gradient(HEIGHT_STOPS, BUCKETS);
const TIME_COLORS = gradient(TIME_STOPS, BUCKETS);

function cssGradient(stops) {
	return 'linear-gradient(90deg,' + stops.map((s, i) => `rgb(${s.join(',')}) ${(i / (stops.length - 1)) * 100}%`).join(',') + ')';
}

function hash(text) {
	let h = 2166136261;
	for (let i = 0; i < text.length; i++) {
		h ^= text.charCodeAt(i);
		h = Math.imul(h, 16777619);
	}
	return h >>> 0;
}

function addDays(date, days) {
	const d = new Date(date + 'T00:00:00Z');
	d.setUTCDate(d.getUTCDate() + days);
	return d.toISOString().slice(0, 10);
}

function escapeHtml(text) {
	return String(text).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

function formatNumber(n) {
	return Math.round(n).toLocaleString();
}

function formatDistance(blocks) {
	return blocks >= 10000 ? (blocks / 1000).toFixed(1) + ' km' : formatNumber(blocks) + ' m';
}

function formatDuration(seconds) {
	if (seconds < 60) {
		return Math.round(seconds) + ' s';
	}
	const h = Math.floor(seconds / 3600);
	const m = Math.round((seconds % 3600) / 60);
	return h > 0 ? `${h} h ${m} min` : `${m} min`;
}

function lowerBound(array, value) {
	let lo = 0;
	let hi = array.length;
	while (lo < hi) {
		const mid = (lo + hi) >> 1;
		if (array[mid] < value) {
			lo = mid + 1;
		} else {
			hi = mid;
		}
	}
	return lo;
}

function upperBound(array, value) {
	let lo = 0;
	let hi = array.length;
	while (lo < hi) {
		const mid = (lo + hi) >> 1;
		if (array[mid] <= value) {
			lo = mid + 1;
		} else {
			hi = mid;
		}
	}
	return lo;
}

let toastTimer = 0;

function toast(message, ms = 2600) {
	const el = $('toast');
	el.textContent = message;
	el.hidden = false;
	clearTimeout(toastTimer);
	toastTimer = setTimeout(() => (el.hidden = true), ms);
}

async function getJson(url) {
	const response = await fetch(url, { cache: 'no-store' });
	if (!response.ok) {
		throw new Error(`${response.status} ${response.statusText}`);
	}
	return response.json();
}

// ---------------------------------------------------------------- state

const state = {
	info: null,
	world: null,
	range: 'today',
	from: null,
	to: null,
	mode: 'paths',
	colorBy: 'player',
	showLive: true,
	showTerrain: true,
	showSpawn: true,
	players: [],
	live: [],
	selected: null,
	search: '',
	view: '2d',
	time: { min: 0, max: 0, current: 0, following: true, trail: 0, playing: false, speed: 600 },
	heightRange: [0, 100],
};

let timeFormat = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit', second: '2-digit' });
let shortTimeFormat = new Intl.DateTimeFormat(undefined, { hour: '2-digit', minute: '2-digit' });
let dateFormat = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric' });

function setZone(zone) {
	try {
		timeFormat = new Intl.DateTimeFormat(undefined, { timeZone: zone, month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit', second: '2-digit' });
		shortTimeFormat = new Intl.DateTimeFormat(undefined, { timeZone: zone, hour: '2-digit', minute: '2-digit' });
		dateFormat = new Intl.DateTimeFormat(undefined, { timeZone: zone, month: 'short', day: 'numeric' });
	} catch (e) {
		// Unknown zone name in this browser: keep the browser's own time zone.
	}
}

const fmtTime = (epoch) => timeFormat.format(new Date(epoch * 1000));
const fmtShort = (epoch) => shortTimeFormat.format(new Date(epoch * 1000));
const fmtDate = (epoch) => dateFormat.format(new Date(epoch * 1000));

function worldInfo() {
	return state.info?.worlds.find((w) => w.name === state.world) || null;
}

function gapLimit() {
	return Math.max(60, (state.info?.intervalSeconds || 5) * 4);
}

// ---------------------------------------------------------------- players

function assignColors(players) {
	const used = new Set();
	const sorted = [...players].sort((a, b) => a.name.localeCompare(b.name));
	for (const player of sorted) {
		let index = hash(player.name.toLowerCase()) % PALETTE.length;
		for (let tries = 0; tries < PALETTE.length && used.has(index); tries++) {
			index = (index + 1) % PALETTE.length;
		}
		if (used.has(index)) {
			player.color = `hsl(${hash(player.name) % 360}, 75%, 62%)`;
		} else {
			used.add(index);
			player.color = PALETTE[index];
		}
	}
}

/** Turns the server's compact track list into typed arrays and works out where paths break. */
function decodePlayers(data, previous) {
	const old = new Map(previous.map((p) => [p.name, p]));
	const limit = gapLimit();
	const players = data.players.map((raw) => {
		const n = raw.points.length / 4;
		const t = new Float64Array(n);
		const x = new Int32Array(n);
		const y = new Int32Array(n);
		const z = new Int32Array(n);
		const breaks = new Uint8Array(n);
		let distance = 0;
		let online = 0;
		let minY = Infinity;
		let maxY = -Infinity;
		let sumY = 0;
		for (let i = 0; i < n; i++) {
			t[i] = raw.start + raw.points[i * 4];
			x[i] = raw.points[i * 4 + 1];
			y[i] = raw.points[i * 4 + 2];
			z[i] = raw.points[i * 4 + 3];
			minY = Math.min(minY, y[i]);
			maxY = Math.max(maxY, y[i]);
			sumY += y[i];
			if (i === 0) {
				breaks[i] = 1;
				continue;
			}
			const dt = t[i] - t[i - 1];
			const step = Math.hypot(x[i] - x[i - 1], y[i] - y[i - 1], z[i] - z[i - 1]);
			// A long pause means the player was offline; a huge jump is a teleport.
			if (dt > limit || step / Math.max(dt, 1) > 120) {
				breaks[i] = 1;
			} else {
				distance += step;
				online += dt;
			}
		}
		const before = old.get(raw.name);
		return {
			name: raw.name, t, x, y, z, breaks, n,
			visible: before ? before.visible : true,
			color: null,
			stats: { distance, online, minY, maxY, avgY: n ? sumY / n : 0, first: t[0], last: t[n - 1] },
		};
	});
	assignColors(players);
	return players;
}

/** Index range [lo, hi) of the points a player shows at the current time. */
function windowOf(player) {
	const { current, trail, following } = state.time;
	const end = following && trail === 0 ? Infinity : current;
	const start = trail > 0 ? end - trail : -Infinity;
	return [lowerBound(player.t, start), upperBound(player.t, end)];
}

function updateHeightRange() {
	let min = Infinity;
	let max = -Infinity;
	for (const p of state.players) {
		if (p.visible && p.n) {
			min = Math.min(min, p.stats.minY);
			max = Math.max(max, p.stats.maxY);
		}
	}
	if (!isFinite(min)) {
		const w = worldInfo();
		min = w ? w.minY : 0;
		max = w ? w.maxY : 256;
	}
	if (max - min < 16) {
		const mid = (min + max) / 2;
		min = Math.floor(mid - 8);
		max = Math.ceil(mid + 8);
	}
	state.heightRange = [min, max];
}

/** Color of one point, as a bucket index into a gradient, or -1 for the player color. */
function bucketOf(player, i) {
	if (state.colorBy === 'height') {
		const [min, max] = state.heightRange;
		return Math.max(0, Math.min(BUCKETS - 1, Math.round(((player.y[i] - min) / (max - min)) * (BUCKETS - 1))));
	}
	if (state.colorBy === 'time') {
		const span = Math.max(1, state.time.max - state.time.min);
		return Math.max(0, Math.min(BUCKETS - 1, Math.round(((player.t[i] - state.time.min) / span) * (BUCKETS - 1))));
	}
	return -1;
}

function colorOf(player, i) {
	const bucket = bucketOf(player, i);
	if (bucket < 0) {
		return player.color;
	}
	return (state.colorBy === 'height' ? HEIGHT_COLORS : TIME_COLORS)[bucket];
}

// ---------------------------------------------------------------- map

const map = L.map('map', {
	crs: L.CRS.Simple,
	minZoom: -6,
	maxZoom: 4,
	zoomSnap: 1,
	zoomControl: false,
	attributionControl: false,
	preferCanvas: true,
	center: [0, 0],
	zoom: -1,
	fadeAnimation: true,
});
L.control.zoom({ position: 'bottomright' }).addTo(map);

const toLatLng = (x, z) => L.latLng(-z, x);

const TerrainLayer = L.TileLayer.extend({
	getTileUrl(coords) {
		return `api/tiles/${encodeURIComponent(state.world)}/${-coords.z}/${coords.x}/${coords.y}.png`;
	},
	createTile(coords, done) {
		const tile = L.TileLayer.prototype.createTile.call(this, coords, done);
		let tries = 0;
		const renderable = state.info?.renderOnRequest && -coords.z <= (state.info?.renderOnRequestMaxZoom ?? 1);
		tile.addEventListener('error', () => {
			// Tiles close up are rendered when first asked for; try again once the render is done.
			if (renderable && tries < 3) {
				tries++;
				setTimeout(() => {
					if (tile.isConnected) {
						tile.src = this.getTileUrl(coords) + '?try=' + tries;
					}
				}, 3000 * tries);
			}
		});
		return tile;
	},
});

let terrainLayer = null;

function resetTerrain() {
	if (terrainLayer) {
		map.removeLayer(terrainLayer);
		terrainLayer = null;
	}
	if (state.showTerrain && state.world) {
		const maxZoom = state.info?.maxZoom ?? 6;
		terrainLayer = new TerrainLayer('', {
			tileSize: 256,
			minZoom: -6,
			maxZoom: 4,
			minNativeZoom: -maxZoom,
			maxNativeZoom: 0,
			noWrap: true,
			keepBuffer: 3,
			updateWhenZooming: false,
			className: 'terrain',
		}).addTo(map);
		terrainLayer.bringToBack();
	}
}

/** Canvas layer that draws all tracks; much faster than one Leaflet polyline per path. */
const TrackLayer = L.Layer.extend({
	onAdd(m) {
		this._canvas = L.DomUtil.create('canvas', 'leaflet-zoom-hide track-canvas');
		this._canvas.style.pointerEvents = 'none';
		m.getPanes().overlayPane.appendChild(this._canvas);
		this._hits = [];
		m.on('moveend zoomend resize viewreset', this._reset, this);
		this._reset();
	},
	onRemove(m) {
		this._canvas.remove();
		m.off('moveend zoomend resize viewreset', this._reset, this);
	},
	_reset() {
		const m = this._map;
		const size = m.getSize();
		const pad = 0.25;
		const dpr = window.devicePixelRatio || 1;
		this._topLeft = m.containerPointToLayerPoint([-size.x * pad, -size.y * pad]).round();
		this._size = size.multiplyBy(1 + pad * 2).round();
		this._dpr = dpr;
		L.DomUtil.setPosition(this._canvas, this._topLeft);
		this._canvas.width = this._size.x * dpr;
		this._canvas.height = this._size.y * dpr;
		this._canvas.style.width = this._size.x + 'px';
		this._canvas.style.height = this._size.y + 'px';
		this.redraw();
	},
	redraw() {
		if (!this._map) {
			return;
		}
		const m = this._map;
		const ctx = this._canvas.getContext('2d');
		const dpr = this._dpr;
		ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
		ctx.clearRect(0, 0, this._size.x, this._size.y);
		const scale = Math.pow(2, m.getZoom());
		const origin = m.getPixelOrigin();
		const offX = -origin.x - this._topLeft.x;
		const offY = -origin.y - this._topLeft.y;
		const hits = [];
		this._hits = hits;
		this._offset = [this._topLeft.x - m.containerPointToLayerPoint([0, 0]).x, this._topLeft.y - m.containerPointToLayerPoint([0, 0]).y];
		const dim = state.selected != null;
		const width = scale >= 1 ? 3 : scale >= 0.25 ? 2.5 : 2;

		const order = state.players.filter((p) => p.visible && p.name !== state.selected);
		const selected = state.players.find((p) => p.name === state.selected && p.visible);
		if (selected) {
			order.push(selected);
		}

		if (state.mode !== 'heat') {
			for (const player of order) {
				const [lo, hi] = windowOf(player);
				if (hi <= lo) {
					continue;
				}
				const faded = dim && player !== selected;
				ctx.globalAlpha = faded ? 0.28 : 1;
				if (state.mode === 'paths') {
					drawPath(ctx, player, lo, hi, scale, offX, offY, width, player === selected, hits);
				} else {
					drawPoints(ctx, player, lo, hi, scale, offX, offY, player === selected, hits);
				}
			}
			ctx.globalAlpha = 1;
		}
		// Where each player was at the chosen time, while replaying.
		if (!state.time.following) {
			for (const player of order) {
				const i = upperBound(player.t, state.time.current) - 1;
				if (i < 0 || state.time.current - player.t[i] > gapLimit()) {
					continue;
				}
				const sx = (player.x[i] + 0.5) * scale + offX;
				const sy = (player.z[i] + 0.5) * scale + offY;
				drawHead(ctx, sx, sy, player.color, player.name);
				hits.push(sx, sy, state.players.indexOf(player), i);
			}
		}
	},
	hitTest(containerPoint, radius = 10) {
		const hits = this._hits;
		if (!hits || !this._offset) {
			return null;
		}
		const px = containerPoint.x - this._offset[0];
		const py = containerPoint.y - this._offset[1];
		let best = null;
		let bestDistance = radius * radius;
		for (let k = 0; k < hits.length; k += 4) {
			const dx = hits[k] - px;
			const dy = hits[k + 1] - py;
			const d = dx * dx + dy * dy;
			if (d <= bestDistance) {
				bestDistance = d;
				best = { player: state.players[hits[k + 2]], index: hits[k + 3] };
			}
		}
		return best;
	},
});

function drawPath(ctx, player, lo, hi, scale, offX, offY, width, highlight, hits) {
	const playerIndex = state.players.indexOf(player);
	const single = state.colorBy === 'player';
	const paths = single ? [new Path2D()] : Array.from({ length: BUCKETS }, () => null);
	let lastX = NaN;
	let lastY = NaN;
	for (let i = lo; i < hi; i++) {
		const sx = (player.x[i] + 0.5) * scale + offX;
		const sy = (player.z[i] + 0.5) * scale + offY;
		const start = player.breaks[i] || i === lo;
		if (!start && Math.abs(sx - lastX) < 1 && Math.abs(sy - lastY) < 1 && i !== hi - 1) {
			continue;
		}
		if (single) {
			if (start) {
				paths[0].moveTo(sx, sy);
			} else {
				paths[0].lineTo(sx, sy);
			}
		} else if (!start) {
			const bucket = bucketOf(player, i);
			const path = paths[bucket] || (paths[bucket] = new Path2D());
			path.moveTo(lastX, lastY);
			path.lineTo(sx, sy);
		} else if (player.breaks[i] && (i + 1 >= hi || player.breaks[i + 1])) {
			// A single position with no path around it: still show it as a dot.
			const bucket = bucketOf(player, i);
			const path = paths[bucket] || (paths[bucket] = new Path2D());
			path.moveTo(sx, sy);
			path.lineTo(sx + 0.01, sy);
		}
		lastX = sx;
		lastY = sy;
		hits.push(sx, sy, playerIndex, i);
	}
	ctx.lineJoin = 'round';
	ctx.lineCap = 'round';
	const all = paths.filter(Boolean);
	// Dark outline first, so paths stay readable on any terrain.
	ctx.strokeStyle = 'rgba(0,0,0,0.55)';
	ctx.lineWidth = width + (highlight ? 4 : 2.5);
	for (const path of all) {
		ctx.stroke(path);
	}
	ctx.lineWidth = width + (highlight ? 1.5 : 0);
	paths.forEach((path, bucket) => {
		if (path) {
			ctx.strokeStyle = single ? player.color : (state.colorBy === 'height' ? HEIGHT_COLORS : TIME_COLORS)[bucket];
			ctx.stroke(path);
		}
	});
}

function drawPoints(ctx, player, lo, hi, scale, offX, offY, highlight, hits) {
	const playerIndex = state.players.indexOf(player);
	const size = (scale >= 1 ? 5 : scale >= 0.25 ? 4 : 3) + (highlight ? 1 : 0);
	const half = size / 2;
	const seen = new Set();
	let color = null;
	for (let i = lo; i < hi; i++) {
		const sx = (player.x[i] + 0.5) * scale + offX;
		const sy = (player.z[i] + 0.5) * scale + offY;
		const key = Math.round(sx / 2) * 65536 + Math.round(sy / 2);
		if (seen.has(key)) {
			continue;
		}
		seen.add(key);
		const c = colorOf(player, i);
		if (c !== color) {
			ctx.fillStyle = c;
			color = c;
		}
		ctx.fillRect(sx - half, sy - half, size, size);
		hits.push(sx, sy, playerIndex, i);
	}
}

function drawHead(ctx, x, y, color, name) {
	ctx.beginPath();
	ctx.arc(x, y, 7, 0, Math.PI * 2);
	ctx.fillStyle = color;
	ctx.fill();
	ctx.lineWidth = 2.5;
	ctx.strokeStyle = '#fff';
	ctx.stroke();
	ctx.font = '600 12px system-ui, sans-serif';
	const w = ctx.measureText(name).width;
	ctx.fillStyle = 'rgba(13,17,23,0.85)';
	ctx.beginPath();
	ctx.roundRect(x + 11, y - 10, w + 12, 20, 6);
	ctx.fill();
	ctx.fillStyle = '#e6edf3';
	ctx.fillText(name, x + 17, y + 4);
}

const trackLayer = new TrackLayer().addTo(map);
let heatLayer = null;

function updateHeat() {
	if (state.mode !== 'heat') {
		if (heatLayer) {
			map.removeLayer(heatLayer);
			heatLayer = null;
		}
		return;
	}
	const points = [];
	for (const player of state.players) {
		if (!player.visible) {
			continue;
		}
		const [lo, hi] = windowOf(player);
		for (let i = lo; i < hi; i++) {
			points.push([-(player.z[i] + 0.5), player.x[i] + 0.5, 1]);
		}
	}
	const options = {
		radius: 16,
		blur: 18,
		minOpacity: 0.3,
		maxZoom: 2,
		max: 1,
		gradient: { 0.2: '#3b0f70', 0.4: '#8c2981', 0.6: '#de4968', 0.8: '#fe9f6d', 1: '#fcfdbf' },
	};
	if (!heatLayer) {
		heatLayer = L.heatLayer(points, options).addTo(map);
	} else {
		heatLayer.setLatLngs(points);
	}
}

// Live players and spawn markers.

const liveLayer = L.layerGroup().addTo(map);
const liveMarkers = new Map();
let spawnMarker = null;

function playerColor(name) {
	const player = state.players.find((p) => p.name === name);
	if (player) {
		return player.color;
	}
	return PALETTE[hash(name.toLowerCase()) % PALETTE.length];
}

function updateLiveMarkers() {
	const visible = state.showLive && state.time.following
		? state.live.filter((p) => p.world === state.world && (state.players.find((q) => q.name === p.name)?.visible ?? true))
		: [];
	const names = new Set(visible.map((p) => p.name));
	for (const [name, marker] of liveMarkers) {
		if (!names.has(name)) {
			liveLayer.removeLayer(marker);
			liveMarkers.delete(name);
		}
	}
	for (const p of visible) {
		const latLng = toLatLng(p.x, p.z);
		let marker = liveMarkers.get(p.name);
		const color = playerColor(p.name);
		if (!marker) {
			marker = L.marker(latLng, {
				icon: L.divIcon({
					className: 'live-marker',
					html: `<div class="pin" style="background:${color};color:${color}"></div><div class="label">${escapeHtml(p.name)}</div>`,
					iconSize: [0, 0],
				}),
				zIndexOffset: 1000,
				keyboard: false,
			});
			marker.on('click', () => selectPlayer(p.name, true));
			marker.on('mouseover', (e) => showTooltip(e.originalEvent, liveTooltip(p.name)));
			marker.on('mouseout', hideTooltip);
			liveLayer.addLayer(marker);
			liveMarkers.set(p.name, marker);
		} else {
			marker.setLatLng(latLng);
		}
	}
}

function liveTooltip(name) {
	const p = state.live.find((q) => q.name === name);
	if (!p) {
		return '';
	}
	return `<div class="row"><span class="sw" style="background:${playerColor(p.name)}"></span><b>${escapeHtml(p.name)}</b><span class="muted">online now</span></div>
		<div class="mono">X ${Math.floor(p.x)} &nbsp;Y ${Math.floor(p.y)} &nbsp;Z ${Math.floor(p.z)}</div>
		<div class="muted">${escapeHtml(p.gameMode)} · ${Math.round(p.health)} health</div>`;
}

function updateSpawnMarker() {
	if (spawnMarker) {
		map.removeLayer(spawnMarker);
		spawnMarker = null;
	}
	const w = worldInfo();
	if (!w || !state.showSpawn) {
		return;
	}
	spawnMarker = L.marker(toLatLng(w.spawn[0] + 0.5, w.spawn[2] + 0.5), {
		icon: L.divIcon({
			className: 'spawn-marker',
			html: '<svg viewBox="0 0 24 24"><path d="M12 2l2.9 6.6 7.1.6-5.4 4.7 1.6 7-6.2-3.7-6.2 3.7 1.6-7L2 9.2l7.1-.6z"/></svg>',
			iconSize: [0, 0],
		}),
		keyboard: false,
	}).addTo(map);
	spawnMarker.on('mouseover', (e) => showTooltip(e.originalEvent, `<b>World spawn</b><div class="mono">X ${w.spawn[0]} &nbsp;Y ${w.spawn[1]} &nbsp;Z ${w.spawn[2]}</div>`));
	spawnMarker.on('mouseout', hideTooltip);
}

// ---------------------------------------------------------------- tooltip and coordinates

function showTooltip(event, html) {
	if (!html) {
		return;
	}
	const el = $('tooltip');
	el.innerHTML = html;
	el.hidden = false;
	const rect = $('app').getBoundingClientRect();
	let left = event.clientX - rect.left;
	const top = event.clientY - rect.top;
	if (left + el.offsetWidth + 30 > rect.width) {
		left -= el.offsetWidth + 28;
	}
	el.style.left = left + 'px';
	el.style.top = top + 'px';
}

function hideTooltip() {
	$('tooltip').hidden = true;
}

function pointTooltip(player, i) {
	return `<div class="row"><span class="sw" style="background:${player.color}"></span><b>${escapeHtml(player.name)}</b></div>
		<div>${fmtTime(player.t[i])}</div>
		<div class="mono">X ${player.x[i]} &nbsp;Y ${player.y[i]} &nbsp;Z ${player.z[i]}</div>`;
}

const heightCache = new Map();

function terrainHeightAt(x, z) {
	if (!state.showTerrain || map.getZoom() < -2) {
		return null;
	}
	const tx = Math.floor(x / 256);
	const tz = Math.floor(z / 256);
	const key = `${state.world}/${tx}/${tz}`;
	const entry = heightCache.get(key);
	if (entry === undefined) {
		heightCache.set(key, null);
		if (heightCache.size > 64) {
			heightCache.delete(heightCache.keys().next().value);
		}
		fetch(`api/heights/${encodeURIComponent(state.world)}/0/${tx}/${tz}.bin`)
			.then((r) => (r.status === 200 ? r.arrayBuffer() : null))
			.then((buffer) => {
				if (buffer && buffer.byteLength === 256 * 256 * 2) {
					heightCache.set(key, new DataView(buffer));
				} else {
					heightCache.delete(key);
				}
			})
			.catch(() => heightCache.delete(key));
		return null;
	}
	if (!entry) {
		return null;
	}
	const px = x - tx * 256;
	const pz = z - tz * 256;
	const h = entry.getInt16((pz * 256 + px) * 2, true);
	return h === -32768 ? null : h;
}

let lastMouse = null;
let hoverFrame = 0;

map.on('mousemove', (e) => {
	lastMouse = e;
	if (!hoverFrame) {
		hoverFrame = requestAnimationFrame(updateHover);
	}
});

map.on('mouseout', () => {
	lastMouse = null;
	$('coords').hidden = true;
	hideTooltip();
});

function updateHover() {
	hoverFrame = 0;
	const e = lastMouse;
	if (!e) {
		return;
	}
	const x = Math.floor(e.latlng.lng);
	const z = Math.floor(-e.latlng.lat);
	const y = terrainHeightAt(x, z);
	const coords = $('coords');
	coords.hidden = false;
	coords.textContent = `X ${x}   Z ${z}` + (y != null ? `   ground Y ${y}` : '');
	const hit = state.mode !== 'heat' || !state.time.following ? trackLayer.hitTest(e.containerPoint) : null;
	if (hit) {
		showTooltip(e.originalEvent, pointTooltip(hit.player, hit.index));
		map.getContainer().style.cursor = 'pointer';
	} else {
		hideTooltip();
		map.getContainer().style.cursor = '';
	}
}

map.on('click', (e) => {
	const hit = trackLayer.hitTest(e.containerPoint);
	if (hit) {
		selectPlayer(hit.player.name, false);
	}
});

map.on('contextmenu', (e) => {
	const x = Math.floor(e.latlng.lng);
	const z = Math.floor(-e.latlng.lat);
	const y = terrainHeightAt(x, z);
	const command = `/tp ${x} ${y != null ? y + 1 : '~'} ${z}`;
	navigator.clipboard?.writeText(command).then(() => toast(`Copied "${command}"`), () => toast(command));
});

map.on('moveend', () => writeHash());

// ---------------------------------------------------------------- sidebar

function renderWorldTabs() {
	const tabs = $('world-tabs');
	tabs.innerHTML = '';
	for (const w of state.info.worlds) {
		const button = document.createElement('button');
		button.className = 'world-tab' + (w.name === state.world ? ' active' : '');
		button.setAttribute('role', 'tab');
		const days = w.dates.length;
		button.innerHTML = `<span class="world-icon ${escapeHtml(w.dimension)}"></span><span class="name">${escapeHtml(w.name)}</span>
			<span class="meta">${days ? days + (days === 1 ? ' day' : ' days') : 'no logs'}</span>`;
		button.addEventListener('click', () => switchWorld(w.name, true));
		tabs.appendChild(button);
	}
}

function renderRangeChips() {
	for (const button of $('range-chips').querySelectorAll('button')) {
		button.classList.toggle('active', button.dataset.range === state.range);
	}
	$('custom-range').hidden = state.range !== 'custom';
	$('date-from').value = state.from;
	$('date-to').value = state.to;
}

function renderPlayers() {
	const list = $('player-list');
	list.innerHTML = '';
	const search = state.search.toLowerCase();
	const liveHere = new Set(state.live.filter((p) => p.world === state.world).map((p) => p.name));
	const entries = [...state.players];
	// People online right now who have nothing logged in this range yet.
	for (const name of liveHere) {
		if (!entries.some((p) => p.name === name)) {
			entries.push({ name, n: 0, visible: true, color: playerColor(name), stats: null, liveOnly: true });
		}
	}
	entries.sort((a, b) => (liveHere.has(b.name) - liveHere.has(a.name)) || b.n - a.n || a.name.localeCompare(b.name));
	$('player-count').textContent = entries.length;
	$('player-search').hidden = entries.length < 8;
	$('player-empty').hidden = entries.length > 0;
	for (const player of entries) {
		if (search && !player.name.toLowerCase().includes(search)) {
			continue;
		}
		const li = document.createElement('li');
		li.className = 'player' + (player.visible ? '' : ' hidden-player') + (player.name === state.selected ? ' selected' : '');
		const meta = player.stats
			? `${formatDistance(player.stats.distance)} · Y ${player.stats.minY} to ${player.stats.maxY}`
			: 'online, nothing logged yet';
		li.innerHTML = `<button class="swatch" style="background:${player.color}" title="Show or hide"></button>
			<div class="info"><div class="pname">${escapeHtml(player.name)}${liveHere.has(player.name) ? '<span class="online-badge">online</span>' : ''}</div>
			<div class="pmeta">${meta}</div></div>
			<button class="focus" title="Zoom to player"><svg viewBox="0 0 24 24"><path d="M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8Zm9 3h-2.1A7 7 0 0 0 13 5.1V3h-2v2.1A7 7 0 0 0 5.1 11H3v2h2.1a7 7 0 0 0 5.9 5.9V21h2v-2.1a7 7 0 0 0 5.9-5.9H21v-2Zm-9 6a5 5 0 1 1 0-10 5 5 0 0 1 0 10Z"/></svg></button>`;
		li.querySelector('.swatch').addEventListener('click', (e) => {
			e.stopPropagation();
			if (player.liveOnly) {
				return;
			}
			player.visible = !player.visible;
			onVisibilityChanged();
		});
		li.querySelector('.focus').addEventListener('click', (e) => {
			e.stopPropagation();
			selectPlayer(player.name, true);
		});
		li.addEventListener('click', () => selectPlayer(player.name === state.selected ? null : player.name, false));
		list.appendChild(li);
	}
}

function onVisibilityChanged() {
	updateHeightRange();
	renderPlayers();
	renderLegend();
	drawActivity();
	redrawAll();
}

function selectPlayer(name, zoom) {
	state.selected = name;
	const player = state.players.find((p) => p.name === name);
	if (player && !player.visible) {
		player.visible = true;
		updateHeightRange();
	}
	renderPlayers();
	renderDetail();
	redrawAll();
	if (name && !$('player-detail').hidden) {
		$('player-detail').scrollIntoView({ block: 'nearest', behavior: 'smooth' });
	}
	if (!zoom || !name) {
		return;
	}
	const live = state.live.find((p) => p.name === name && p.world === state.world);
	if (live && state.time.following) {
		map.setView(toLatLng(live.x, live.z), Math.max(map.getZoom(), -1));
	} else if (player && player.n) {
		const [lo, hi] = windowOf(player);
		const from = hi > lo ? lo : 0;
		const to = hi > lo ? hi : player.n;
		const bounds = L.latLngBounds([]);
		for (let i = from; i < to; i++) {
			bounds.extend(toLatLng(player.x[i], player.z[i]));
		}
		map.fitBounds(bounds.pad(0.15), { maxZoom: 0 });
	}
	if (state.view === '3d' && view3d) {
		const c = map.getCenter();
		view3d.loadArea(state.world, Math.round(c.lng), Math.round(-c.lat), Number($('area-size').value), worldInfo());
	}
}

function renderDetail() {
	const player = state.players.find((p) => p.name === state.selected);
	const box = $('player-detail');
	if (!player || !player.stats) {
		box.hidden = true;
		return;
	}
	box.hidden = false;
	$('detail-name').innerHTML = `<span class="sw" style="display:inline-block;width:10px;height:10px;border-radius:3px;background:${player.color};margin-right:6px"></span>${escapeHtml(player.name)}`;
	const s = player.stats;
	const stats = [
		['Distance', formatDistance(s.distance)],
		['Time online', formatDuration(s.online)],
		['Lowest Y', s.minY],
		['Highest Y', s.maxY],
		['First seen', fmtTime(s.first)],
		['Last seen', fmtTime(s.last)],
	];
	$('detail-stats').innerHTML = stats.map(([k, v]) => `<div class="stat"><div class="k">${k}</div><div class="v">${escapeHtml(v)}</div></div>`).join('');
	drawHeightChart();
}

function drawHeightChart() {
	const player = state.players.find((p) => p.name === state.selected);
	const canvas = $('height-chart');
	if (!player || $('player-detail').hidden) {
		return;
	}
	const dpr = window.devicePixelRatio || 1;
	const w = canvas.clientWidth;
	const h = canvas.clientHeight;
	canvas.width = w * dpr;
	canvas.height = h * dpr;
	const ctx = canvas.getContext('2d');
	ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
	ctx.clearRect(0, 0, w, h);
	const t0 = player.t[0];
	const t1 = Math.max(player.t[player.n - 1], t0 + 1);
	const minY = player.stats.minY - 2;
	const maxY = player.stats.maxY + 2;
	const left = 30;
	const px = (t) => left + ((t - t0) / (t1 - t0)) * (w - left - 4);
	const py = (y) => 6 + (1 - (y - minY) / (maxY - minY)) * (h - 22);
	ctx.font = '10px system-ui, sans-serif';
	ctx.fillStyle = '#8b96a5';
	ctx.strokeStyle = 'rgba(255,255,255,0.07)';
	ctx.lineWidth = 1;
	for (const y of [player.stats.minY, Math.round((player.stats.minY + player.stats.maxY) / 2), player.stats.maxY]) {
		ctx.beginPath();
		ctx.moveTo(left, Math.round(py(y)) + 0.5);
		ctx.lineTo(w, Math.round(py(y)) + 0.5);
		ctx.stroke();
		ctx.fillText(String(y), 2, py(y) + 3);
	}
	const sea = worldInfo()?.seaLevel;
	if (sea != null && sea > minY && sea < maxY) {
		ctx.strokeStyle = 'rgba(96,165,250,0.5)';
		ctx.setLineDash([3, 3]);
		ctx.beginPath();
		ctx.moveTo(left, py(sea));
		ctx.lineTo(w, py(sea));
		ctx.stroke();
		ctx.setLineDash([]);
	}
	ctx.fillText(fmtShort(t0), left, h - 3);
	const endLabel = fmtShort(t1);
	ctx.fillText(endLabel, w - ctx.measureText(endLabel).width - 2, h - 3);
	ctx.strokeStyle = player.color;
	ctx.lineWidth = 1.5;
	ctx.beginPath();
	for (let i = 0; i < player.n; i++) {
		if (player.breaks[i]) {
			ctx.moveTo(px(player.t[i]), py(player.y[i]));
		} else {
			ctx.lineTo(px(player.t[i]), py(player.y[i]));
		}
	}
	ctx.stroke();
	if (!state.time.following) {
		const x = px(state.time.current);
		ctx.strokeStyle = '#fff';
		ctx.lineWidth = 1;
		ctx.beginPath();
		ctx.moveTo(x, 4);
		ctx.lineTo(x, h - 16);
		ctx.stroke();
	}
}

function renderLegend() {
	const legend = $('legend');
	if (state.colorBy === 'player') {
		legend.hidden = true;
		return;
	}
	legend.hidden = false;
	if (state.colorBy === 'height') {
		const [min, max] = state.heightRange;
		legend.innerHTML = `<div class="bar" style="background:${cssGradient(HEIGHT_STOPS)}"></div><div class="ends"><span>Y ${min}</span><span>Y ${max}</span></div>`;
	} else {
		legend.innerHTML = `<div class="bar" style="background:${cssGradient(TIME_STOPS)}"></div><div class="ends"><span>${state.time.min ? fmtTime(state.time.min) : ''}</span><span>${state.time.max ? fmtTime(state.time.max) : ''}</span></div>`;
	}
}

function renderSummary() {
	const total = state.players.reduce((sum, p) => sum + p.n, 0);
	const w = worldInfo();
	const days = w ? w.dates.filter((d) => d >= state.from && d <= state.to).length : 0;
	$('range-summary').textContent = total
		? `${state.players.length} ${state.players.length === 1 ? 'player' : 'players'} · ${formatNumber(total)} positions · ${days} ${days === 1 ? 'day' : 'days'} with logs`
		: 'No positions logged in this time range.';
}

// ---------------------------------------------------------------- timeline

function resetTimeline() {
	let min = Infinity;
	let max = -Infinity;
	for (const p of state.players) {
		if (p.n) {
			min = Math.min(min, p.t[0]);
			max = Math.max(max, p.t[p.n - 1]);
		}
	}
	if (!isFinite(min)) {
		min = max = state.info.now;
	}
	const t = state.time;
	const wasFollowing = t.following;
	t.min = min;
	t.max = Math.max(max, min + 1);
	if (wasFollowing || t.current > t.max || t.current < t.min) {
		t.current = t.max;
		t.following = true;
	}
	updateTimeUi();
	drawActivity();
}

function updateTimeUi() {
	const t = state.time;
	const slider = $('time-slider');
	slider.value = t.following ? 1000 : Math.round(((t.current - t.min) / (t.max - t.min)) * 1000);
	$('time-start').textContent = state.players.length ? fmtTime(t.min) : '';
	$('time-end').textContent = state.players.length ? fmtTime(t.max) : '';
	$('time-current').textContent = !state.players.length ? 'No data'
		: t.following ? (t.trail ? 'Latest · last ' + $('trail').selectedOptions[0].textContent : 'Showing everything')
			: fmtTime(t.current);
	$('play').classList.toggle('playing', t.playing);
}

function drawActivity() {
	const canvas = $('activity');
	const dpr = window.devicePixelRatio || 1;
	const w = canvas.clientWidth;
	const h = canvas.clientHeight;
	if (!w) {
		return;
	}
	canvas.width = w * dpr;
	canvas.height = h * dpr;
	const ctx = canvas.getContext('2d');
	ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
	ctx.clearRect(0, 0, w, h);
	const bins = Math.max(10, Math.floor(w / 3));
	const counts = new Float64Array(bins);
	const { min, max } = state.time;
	const span = Math.max(1, max - min);
	for (const p of state.players) {
		if (!p.visible) {
			continue;
		}
		for (let i = 0; i < p.n; i++) {
			counts[Math.min(bins - 1, Math.floor(((p.t[i] - min) / span) * bins))]++;
		}
	}
	const peak = Math.max(1, ...counts);
	ctx.fillStyle = 'rgba(94,234,212,0.35)';
	const bw = w / bins;
	for (let b = 0; b < bins; b++) {
		if (counts[b]) {
			const bh = Math.max(2, Math.sqrt(counts[b] / peak) * (h - 2));
			ctx.fillRect(b * bw, h - bh, Math.max(1, bw - 1), bh);
		}
	}
}

let playFrame = 0;
let lastPlayTime = 0;

function setPlaying(playing) {
	const t = state.time;
	if (playing && !state.players.length) {
		return;
	}
	t.playing = playing;
	if (playing) {
		if (t.following || t.current >= t.max) {
			t.current = t.min;
		}
		t.following = false;
		lastPlayTime = performance.now();
		playFrame = requestAnimationFrame(playStep);
	} else {
		cancelAnimationFrame(playFrame);
	}
	updateTimeUi();
	updateLiveMarkers();
}

function playStep(now) {
	const t = state.time;
	const dt = Math.min(0.1, (now - lastPlayTime) / 1000);
	lastPlayTime = now;
	t.current += dt * t.speed;
	if (t.current >= t.max) {
		t.current = t.max;
		t.following = true;
		t.playing = false;
		updateTimeUi();
		onTimeChanged();
		return;
	}
	updateTimeUi();
	onTimeChanged();
	playFrame = requestAnimationFrame(playStep);
}

let heatTimer = 0;

function onTimeChanged() {
	trackLayer.redraw();
	if (state.mode === 'heat') {
		// Rebuilding the heatmap is expensive; do it at most a few times per second.
		if (!heatTimer) {
			heatTimer = setTimeout(() => {
				heatTimer = 0;
				updateHeat();
			}, 120);
		}
	}
	drawHeightChart();
	updateLiveMarkers();
	update3dTracks();
}

$('time-slider').addEventListener('input', (e) => {
	const t = state.time;
	const value = Number(e.target.value);
	setPlaying(false);
	t.following = value >= 1000;
	t.current = t.following ? t.max : t.min + (value / 1000) * (t.max - t.min);
	updateTimeUi();
	onTimeChanged();
});

$('play').addEventListener('click', () => setPlaying(!state.time.playing));

$('trail').addEventListener('change', (e) => {
	state.time.trail = Number(e.target.value);
	updateTimeUi();
	onTimeChanged();
});

$('speed').addEventListener('change', (e) => {
	state.time.speed = Number(e.target.value);
});

document.addEventListener('keydown', (e) => {
	if (e.target.matches('input, select, textarea')) {
		return;
	}
	const t = state.time;
	if (e.code === 'Space') {
		e.preventDefault();
		setPlaying(!t.playing);
	} else if (e.code === 'ArrowLeft' || e.code === 'ArrowRight') {
		setPlaying(false);
		const step = (t.max - t.min) / 200 * (e.shiftKey ? 10 : 1);
		t.current = Math.max(t.min, Math.min(t.max, (t.following ? t.max : t.current) + (e.code === 'ArrowLeft' ? -step : step)));
		t.following = t.current >= t.max;
		updateTimeUi();
		onTimeChanged();
	}
});

// ---------------------------------------------------------------- data loading

let tracksRequest = 0;

async function loadTracks(fit) {
	const request = ++tracksRequest;
	const url = `api/tracks?world=${encodeURIComponent(state.world)}&from=${state.from}&to=${state.to}`;
	let data;
	try {
		data = await getJson(url);
	} catch (e) {
		toast('Could not load positions: ' + e.message);
		return;
	}
	if (request !== tracksRequest) {
		return;
	}
	state.players = decodePlayers(data, state.players);
	if (state.selected && !state.players.some((p) => p.name === state.selected)) {
		state.selected = null;
	}
	updateHeightRange();
	resetTimeline();
	renderPlayers();
	renderDetail();
	renderLegend();
	renderSummary();
	redrawAll();
	if (fit) {
		fitToData();
	}
}

function fitToData() {
	const bounds = L.latLngBounds([]);
	for (const p of state.players) {
		if (!p.visible) {
			continue;
		}
		const step = Math.max(1, Math.floor(p.n / 2000));
		for (let i = 0; i < p.n; i += step) {
			bounds.extend(toLatLng(p.x[i], p.z[i]));
		}
	}
	for (const p of state.live) {
		if (p.world === state.world) {
			bounds.extend(toLatLng(p.x, p.z));
		}
	}
	if (bounds.isValid()) {
		map.fitBounds(bounds.pad(0.1), { maxZoom: 0 });
	} else {
		const w = worldInfo();
		map.setView(w ? toLatLng(w.spawn[0], w.spawn[2]) : [0, 0], -1);
	}
}

function redrawAll() {
	trackLayer.redraw();
	updateHeat();
	updateLiveMarkers();
	update3dTracks();
}

function setRange(kind) {
	const today = state.info.today;
	state.range = kind;
	if (kind === 'today') {
		state.from = state.to = today;
	} else if (kind === 'yesterday') {
		state.from = state.to = addDays(today, -1);
	} else if (kind === '7') {
		state.from = addDays(today, -6);
		state.to = today;
	} else if (kind === '30') {
		state.from = addDays(today, -29);
		state.to = today;
	}
	renderRangeChips();
}

function defaultRange() {
	const w = worldInfo();
	if (!w || !w.dates.length || w.dates.includes(state.info.today)) {
		setRange('today');
		return;
	}
	const last = w.dates[w.dates.length - 1];
	state.range = 'custom';
	state.from = state.to = last;
	renderRangeChips();
}

function switchWorld(name, fit) {
	if (name === state.world && !fit) {
		return;
	}
	state.world = name;
	state.selected = null;
	state.players = [];
	heightCache.clear();
	renderWorldTabs();
	defaultRange();
	resetTerrain();
	updateSpawnMarker();
	for (const marker of liveMarkers.values()) {
		liveLayer.removeLayer(marker);
	}
	liveMarkers.clear();
	loadTracks(fit).then(() => {
		if (state.view === '3d') {
			open3d();
		}
	});
	writeHash();
}

function rangeIncludesToday() {
	return state.to >= state.info.today;
}

async function pollLive() {
	try {
		const data = await getJson('api/live');
		state.live = data.players;
		updateLiveMarkers();
		update3dLive();
		const online = state.live.length;
		$('server-status').innerHTML = `<span class="dot on"></span>${online} ${online === 1 ? 'player' : 'players'} online`;
		if (!$('player-list').matches(':hover')) {
			renderPlayers();
		}
	} catch (e) {
		$('server-status').innerHTML = '<span class="dot off"></span>Server not reachable';
	}
}

async function pollInfo() {
	try {
		const info = await getJson('api/info');
		const todayChanged = state.info && info.today !== state.info.today;
		state.info = info;
		renderWorldTabs();
		renderFooter();
		if (todayChanged && state.range !== 'custom') {
			setRange(state.range);
		}
		if (rangeIncludesToday() && !state.time.playing) {
			loadTracks(false);
		}
	} catch (e) {
		// pollLive shows that the server is gone.
	}
}

function renderFooter() {
	const info = state.info;
	$('footer-info').textContent = `CordLog ${info.version} · logs every ${info.intervalSeconds} s` + (info.logging ? '' : ' (logging is off)')
		+ ` · times in ${info.zone}`;
}

// ---------------------------------------------------------------- URL hash

function readHash() {
	const params = new URLSearchParams(location.hash.slice(1));
	return Object.fromEntries(params.entries());
}

let hashTimer = 0;

function writeHash() {
	clearTimeout(hashTimer);
	hashTimer = setTimeout(() => {
		if (!state.world) {
			return;
		}
		const c = map.getCenter();
		const params = new URLSearchParams({
			world: state.world,
			x: Math.round(c.lng),
			z: Math.round(-c.lat),
			zoom: map.getZoom(),
		});
		if (state.view === '3d') {
			params.set('view', '3d');
		}
		history.replaceState(null, '', '#' + params.toString());
	}, 300);
}

// ---------------------------------------------------------------- 2.5D view

let view3d = null;

function tracksFor3d() {
	return state.players.filter((p) => p.visible).map((p) => {
		const [lo, hi] = windowOf(p);
		return { player: p, lo, hi, selected: p.name === state.selected, dim: state.selected != null && p.name !== state.selected };
	});
}

function headsFor3d() {
	if (state.time.following) {
		return state.showLive
			? state.live.filter((p) => p.world === state.world && (state.players.find((q) => q.name === p.name)?.visible ?? true))
				.map((p) => ({ name: p.name, x: p.x, y: p.y, z: p.z, color: playerColor(p.name), live: true }))
			: [];
	}
	const heads = [];
	for (const p of state.players) {
		if (!p.visible) {
			continue;
		}
		const i = upperBound(p.t, state.time.current) - 1;
		if (i >= 0 && state.time.current - p.t[i] <= gapLimit()) {
			heads.push({ name: p.name, x: p.x[i] + 0.5, y: p.y[i], z: p.z[i] + 0.5, color: p.color, live: false });
		}
	}
	return heads;
}

let tracks3dTimer = 0;

function update3dTracks() {
	if (state.view !== '3d' || !view3d) {
		return;
	}
	if (!tracks3dTimer) {
		tracks3dTimer = setTimeout(() => {
			tracks3dTimer = 0;
			view3d.setTracks(tracksFor3d(), colorOf);
			view3d.setHeads(headsFor3d());
		}, state.time.playing ? 80 : 0);
	}
}

function update3dLive() {
	if (state.view === '3d' && view3d && state.time.following) {
		view3d.setHeads(headsFor3d());
	}
}

function open3d() {
	if (!view3d) {
		view3d = new View3D($('view3d'), {
			world: () => state.world,
			onHover: (hit, event) => {
				if (hit) {
					showTooltip(event, hit.player ? pointTooltip(hit.player, hit.index) : hit.html);
				} else {
					hideTooltip();
				}
			},
			onLoading: (loading) => ($('view3d-loading').hidden = !loading),
			onEmpty: () => toast('No terrain is rendered around this spot yet. Paths are still shown at their height; '
				+ 'move the 2D map to an area with terrain, or run /cordlog render there.', 7000),
			onPick: (hit) => selectPlayer(hit.player.name, false),
			onRecenter: (x, z) => {
				map.setView(toLatLng(x, z), map.getZoom(), { animate: false });
				writeHash();
				open3d();
			},
			onCoords: (x, y, z) => {
				const coords = $('coords');
				coords.hidden = x == null;
				if (x != null) {
					coords.textContent = `X ${x}   Z ${z}` + (y != null ? `   ground Y ${y}` : '');
				}
			},
		});
	}
	const c = map.getCenter();
	view3d.setExaggeration(Number($('exaggeration').value));
	view3d.loadArea(state.world, Math.round(c.lng), Math.round(-c.lat), Number($('area-size').value), worldInfo())
		.then(() => {
			view3d.setTracks(tracksFor3d(), colorOf);
			view3d.setHeads(headsFor3d());
		});
}

function setView(view) {
	if (view === '3d' && !View3D.supported()) {
		toast('Your browser does not support WebGL, so the 2.5D view is not available.');
		return;
	}
	state.view = view;
	for (const button of $('view-switch').querySelectorAll('button')) {
		button.classList.toggle('active', button.dataset.view === view);
	}
	$('view3d').hidden = view !== '3d';
	$('map').style.visibility = view === '3d' ? 'hidden' : '';
	$('options3d').hidden = view !== '3d';
	$('coords').hidden = true;
	hideTooltip();
	if (view === '3d') {
		open3d();
		view3d.show();
	} else {
		view3d?.hide();
		map.invalidateSize();
	}
	writeHash();
}

$('view-switch').addEventListener('click', (e) => {
	const button = e.target.closest('button');
	if (button) {
		setView(button.dataset.view);
	}
});

$('exaggeration').addEventListener('input', (e) => {
	const value = Number(e.target.value);
	$('exaggeration-value').textContent = value + 'x';
	view3d?.setExaggeration(value);
});

$('area-size').addEventListener('change', () => open3d());
$('reload3d').addEventListener('click', () => {
	view3d?.clearCache();
	open3d();
});

// ---------------------------------------------------------------- controls

$('range-chips').addEventListener('click', (e) => {
	const button = e.target.closest('button');
	if (!button) {
		return;
	}
	if (button.dataset.range === 'custom') {
		state.range = 'custom';
		renderRangeChips();
		return;
	}
	setRange(button.dataset.range);
	state.time.following = true;
	loadTracks(true);
});

for (const id of ['date-from', 'date-to']) {
	$(id).addEventListener('change', () => {
		let from = $('date-from').value;
		let to = $('date-to').value;
		if (!from || !to) {
			return;
		}
		if (to < from) {
			[from, to] = [to, from];
		}
		state.from = from;
		state.to = to;
		state.time.following = true;
		renderRangeChips();
		loadTracks(true);
	});
}

$('mode-switch').addEventListener('click', (e) => {
	const button = e.target.closest('button');
	if (!button) {
		return;
	}
	state.mode = button.dataset.mode;
	for (const b of $('mode-switch').querySelectorAll('button')) {
		b.classList.toggle('active', b === button);
	}
	// A heatmap has its own colors.
	$('color-switch').classList.toggle('disabled', state.mode === 'heat');
	$('legend').classList.toggle('disabled', state.mode === 'heat');
	redrawAll();
});

$('color-switch').addEventListener('click', (e) => {
	const button = e.target.closest('button');
	if (!button) {
		return;
	}
	state.colorBy = button.dataset.color;
	for (const b of $('color-switch').querySelectorAll('button')) {
		b.classList.toggle('active', b === button);
	}
	renderLegend();
	redrawAll();
});

$('toggle-live').addEventListener('change', (e) => {
	state.showLive = e.target.checked;
	updateLiveMarkers();
	update3dLive();
});

$('toggle-terrain').addEventListener('change', (e) => {
	state.showTerrain = e.target.checked;
	resetTerrain();
});

$('toggle-spawn').addEventListener('change', (e) => {
	state.showSpawn = e.target.checked;
	updateSpawnMarker();
});

$('players-all').addEventListener('click', () => {
	state.players.forEach((p) => (p.visible = true));
	onVisibilityChanged();
});

$('players-none').addEventListener('click', () => {
	state.players.forEach((p) => (p.visible = false));
	state.selected = null;
	renderDetail();
	onVisibilityChanged();
});

$('player-search').addEventListener('input', (e) => {
	state.search = e.target.value;
	renderPlayers();
});

$('detail-close').addEventListener('click', () => selectPlayer(null, false));
$('sidebar-open').addEventListener('click', () => $('app').classList.add('sidebar-open'));
$('sidebar-close').addEventListener('click', () => $('app').classList.remove('sidebar-open'));

window.addEventListener('resize', () => {
	drawActivity();
	drawHeightChart();
});

// ---------------------------------------------------------------- start

async function start() {
	try {
		state.info = await getJson('api/info');
	} catch (e) {
		$('server-status').innerHTML = '<span class="dot off"></span>Server not reachable';
		toast('Could not reach the server. Is it running?', 6000);
		setTimeout(start, 5000);
		return;
	}
	setZone(state.info.zone);
	renderFooter();
	if (!state.info.worlds.length) {
		toast('The server has no worlds loaded.');
		return;
	}
	const hash = readHash();
	const fromHash = state.info.worlds.find((w) => w.name === hash.world);
	const withToday = state.info.worlds.find((w) => w.dates.includes(state.info.today));
	const first = fromHash || withToday || state.info.worlds[0];
	const hasPosition = fromHash && hash.x != null && hash.z != null;
	switchWorld(first.name, !hasPosition);
	if (hasPosition) {
		map.setView(toLatLng(Number(hash.x), Number(hash.z)), Number(hash.zoom ?? -1), { animate: false });
	}
	if (hash.view === '3d') {
		setView('3d');
	}
	pollLive();
	setInterval(() => {
		if (!document.hidden) {
			pollLive();
		}
	}, 2000);
	setInterval(() => {
		if (!document.hidden) {
			pollInfo();
		}
	}, 30000);
}

// Handy for debugging in the browser console.
window.cordlog = { state, map, view3d: () => view3d };

start();
