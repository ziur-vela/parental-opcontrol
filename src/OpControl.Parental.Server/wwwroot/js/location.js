// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Job 42: Location page map. MapLibre and its CSS are injected only when this
// page calls ocpLocationInit, so other dashboard pages never download them.
(function () {
    var state = {
        map: null,
        dotNet: null,
        darkUrl: '',
        lightUrl: '',
        theme: 'dark',
        data: { points: [], places: [], current: null, selected: null, preview: null, picking: false },
        observer: null,
        loadErrorSent: false,
        ready: false,
        pendingFit: true,
        loading: false,
        waiters: []
    };
    var PLACE_COLORS = ['#a9d08a', '#8fc1e0', '#ffb547', '#e28ab5', '#b69df0', '#f08a7a'];

    function whenLoaded(callback) {
        if (window.maplibregl) { callback(); return; }
        if (state.loading) { state.waiters.push(callback); return; }
        state.loading = true;
        var css = document.createElement('link');
        css.rel = 'stylesheet';
        css.href = '/vendor/maplibre/maplibre-gl.css';
        document.head.appendChild(css);
        var script = document.createElement('script');
        script.src = '/vendor/maplibre/maplibre-gl.js';
        script.onload = function () {
            state.loading = false;
            callback();
            state.waiters.forEach(function (fn) { try { fn(); } catch (e) { } });
            state.waiters = [];
        };
        script.onerror = function () {
            state.loading = false;
            notifyError('MapLibre could not load');
            state.waiters = [];
        };
        document.head.appendChild(script);
    }

    function currentTheme() {
        return document.body.classList.contains('t-light') ? 'light' : 'dark';
    }

    function styleUrl() {
        return state.theme === 'light' ? state.lightUrl : state.darkUrl;
    }

    function notifyError(message) {
        if (state.loadErrorSent) return;
        state.loadErrorSent = true;
        if (state.dotNet) {
            try { state.dotNet.invokeMethodAsync('OnMapError', String(message || '')); } catch (e) { }
        }
    }

    function destination(lat, lon, distanceMeters, bearingDeg) {
        var R = 6378137;
        var d = distanceMeters / R;
        var brng = bearingDeg * Math.PI / 180;
        var lat1 = lat * Math.PI / 180;
        var lon1 = lon * Math.PI / 180;
        var lat2 = Math.asin(Math.sin(lat1) * Math.cos(d) + Math.cos(lat1) * Math.sin(d) * Math.cos(brng));
        var lon2 = lon1 + Math.atan2(Math.sin(brng) * Math.sin(d) * Math.cos(lat1), Math.cos(d) - Math.sin(lat1) * Math.sin(lat2));
        return [lon2 * 180 / Math.PI, lat2 * 180 / Math.PI];
    }

    function circlePolygon(lat, lon, radiusMeters) {
        var ring = [];
        var steps = 48;
        for (var i = 0; i <= steps; i++) {
            ring.push(destination(lat, lon, radiusMeters, (360 / steps) * i));
        }
        return { type: 'Feature', geometry: { type: 'Polygon', coordinates: [ring] }, properties: {} };
    }

    function updateSources(fit) {
        var map = state.map;
        // isStyleLoaded() is false right after sources are added, so keep our own flag
        // and remember a requested fit until the layers exist.
        if (fit) state.pendingFit = true;
        if (!map || !state.ready) return;
        fit = state.pendingFit;
        var data = state.data;
        var places = data.places || [];
        var points = data.points || [];
        var placeFeatures = places.map(function (p, index) {
            var color = p.color || PLACE_COLORS[index % PLACE_COLORS.length];
            return {
                type: 'Feature',
                geometry: { type: 'Point', coordinates: [p.lon, p.lat] },
                properties: { id: p.id, name: p.name, color: color, radius: p.radius }
            };
        });
        var radiusFeatures = places.map(function (p, index) {
            var color = p.color || PLACE_COLORS[index % PLACE_COLORS.length];
            var feature = circlePolygon(p.lat, p.lon, p.radius || 150);
            feature.properties = { color: color };
            return feature;
        });
        var pathFeature = {
            type: 'Feature',
            geometry: {
                type: 'LineString',
                coordinates: points.map(function (p) { return [p.lon, p.lat]; })
            },
            properties: {}
        };
        var currentFeatures = [];
        if (data.current) {
            var acc = circlePolygon(data.current.lat, data.current.lon, data.current.accuracy || 20);
            acc.properties = { kind: 'accuracy' };
            currentFeatures.push(acc);
            currentFeatures.push({
                type: 'Feature',
                geometry: { type: 'Point', coordinates: [data.current.lon, data.current.lat] },
                properties: { kind: 'current' }
            });
        }
        var selectedFeatures = [];
        if (data.selected) {
            var sacc = circlePolygon(data.selected.lat, data.selected.lon, data.selected.accuracy || 20);
            sacc.properties = { kind: 'accuracy' };
            selectedFeatures.push(sacc);
            selectedFeatures.push({
                type: 'Feature',
                geometry: { type: 'Point', coordinates: [data.selected.lon, data.selected.lat] },
                properties: { kind: 'selected' }
            });
        }
        var previewFeatures = [];
        if (data.preview) {
            previewFeatures.push({
                type: 'Feature',
                geometry: { type: 'Point', coordinates: [data.preview.lon, data.preview.lat] },
                properties: {}
            });
        }

        setSource('places', { type: 'FeatureCollection', features: placeFeatures });
        setSource('place-radius', { type: 'FeatureCollection', features: radiusFeatures });
        setSource('path', { type: 'FeatureCollection', features: points.length > 1 ? [pathFeature] : [] });
        setSource('current-acc', { type: 'FeatureCollection', features: currentFeatures.filter(function (f) { return f.properties.kind === 'accuracy'; }) });
        setSource('current-dot', { type: 'FeatureCollection', features: currentFeatures.filter(function (f) { return f.properties.kind === 'current'; }) });
        setSource('selected-acc', { type: 'FeatureCollection', features: selectedFeatures.filter(function (f) { return f.properties.kind === 'accuracy'; }) });
        setSource('selected-dot', { type: 'FeatureCollection', features: selectedFeatures.filter(function (f) { return f.properties.kind === 'selected'; }) });
        setSource('preview', { type: 'FeatureCollection', features: previewFeatures });

        if (fit) {
            var coords = [];
            points.forEach(function (p) { coords.push([p.lon, p.lat]); });
            places.forEach(function (p) { coords.push([p.lon, p.lat]); });
            if (data.current) coords.push([data.current.lon, data.current.lat]);
            if (coords.length > 0) state.pendingFit = false;
            if (coords.length === 1) {
                map.easeTo({ center: coords[0], zoom: 15, duration: 0 });
            } else if (coords.length > 1) {
                var minLon = coords[0][0], maxLon = coords[0][0], minLat = coords[0][1], maxLat = coords[0][1];
                coords.forEach(function (c) {
                    if (c[0] < minLon) minLon = c[0];
                    if (c[0] > maxLon) maxLon = c[0];
                    if (c[1] < minLat) minLat = c[1];
                    if (c[1] > maxLat) maxLat = c[1];
                });
                map.fitBounds([[minLon, minLat], [maxLon, maxLat]], { padding: 48, maxZoom: 16, duration: 0 });
            }
        }
    }

    function setSource(id, data) {
        var map = state.map;
        if (map.getSource(id)) {
            map.getSource(id).setData(data);
        }
    }

    function buildLayers() {
        var map = state.map;
        if (!map) return;
        if (!map.getSource('places')) map.addSource('places', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
        if (!map.getSource('place-radius')) map.addSource('place-radius', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
        if (!map.getSource('path')) map.addSource('path', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
        if (!map.getSource('current-acc')) map.addSource('current-acc', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
        if (!map.getSource('current-dot')) map.addSource('current-dot', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
        if (!map.getSource('selected-acc')) map.addSource('selected-acc', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
        if (!map.getSource('selected-dot')) map.addSource('selected-dot', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
        if (!map.getSource('preview')) map.addSource('preview', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });

        addLayerIfMissing('place-radius-fill', {
            id: 'place-radius-fill', type: 'fill', source: 'place-radius',
            paint: { 'fill-color': ['get', 'color'], 'fill-opacity': 0.16 }
        });
        addLayerIfMissing('place-radius-line', {
            id: 'place-radius-line', type: 'line', source: 'place-radius',
            paint: { 'line-color': ['get', 'color'], 'line-width': 2 }
        });
        addLayerIfMissing('current-acc-fill', {
            id: 'current-acc-fill', type: 'fill', source: 'current-acc',
            paint: { 'fill-color': '#3cc9a7', 'fill-opacity': 0.15 }
        });
        addLayerIfMissing('current-acc-line', {
            id: 'current-acc-line', type: 'line', source: 'current-acc',
            paint: { 'line-color': '#3cc9a7', 'line-width': 2 }
        });
        addLayerIfMissing('selected-acc-fill', {
            id: 'selected-acc-fill', type: 'fill', source: 'selected-acc',
            paint: { 'fill-color': '#ffffff', 'fill-opacity': 0.10 }
        });
        addLayerIfMissing('selected-acc-line', {
            id: 'selected-acc-line', type: 'line', source: 'selected-acc',
            paint: { 'line-color': '#ffffff', 'line-width': 2 }
        });
        addLayerIfMissing('places-dot', {
            id: 'places-dot', type: 'circle', source: 'places',
            paint: {
                'circle-radius': 8,
                'circle-color': ['get', 'color'],
                'circle-stroke-color': '#25261f',
                'circle-stroke-width': 2
            }
        });
        addLayerIfMissing('path-line', {
            id: 'path-line', type: 'line', source: 'path',
            layout: { 'line-cap': 'round', 'line-join': 'round' },
            paint: { 'line-color': '#8fc1e0', 'line-width': 4, 'line-opacity': 0.85 }
        });
        addLayerIfMissing('selected-dot', {
            id: 'selected-dot', type: 'circle', source: 'selected-dot',
            paint: { 'circle-radius': 9, 'circle-color': '#ffffff', 'circle-stroke-color': '#25261f', 'circle-stroke-width': 2 }
        });
        addLayerIfMissing('current-dot', {
            id: 'current-dot', type: 'circle', source: 'current-dot',
            paint: { 'circle-radius': 9, 'circle-color': '#3cc9a7', 'circle-stroke-color': '#ffffff', 'circle-stroke-width': 2 }
        });
        addLayerIfMissing('preview-dot', {
            id: 'preview-dot', type: 'circle', source: 'preview',
            paint: { 'circle-radius': 10, 'circle-color': '#ffb547', 'circle-stroke-color': '#25261f', 'circle-stroke-width': 2 }
        });
        updateSources(false);
    }

    function addLayerIfMissing(id, layer) {
        var map = state.map;
        if (!map.getLayer(id)) map.addLayer(layer);
    }

    function onStyleLoaded() {
        state.loadErrorSent = false;
        state.ready = true;
        buildLayers();
    }

    window.ocpLocationInit = function (dotNetRef, options) {
        window.ocpLocationDispose();
        state.dotNet = dotNetRef;
        state.darkUrl = options.darkStyle;
        state.lightUrl = options.lightStyle;
        state.theme = currentTheme();
        state.data = { points: [], places: [], current: null, selected: null, preview: null, picking: false };
        whenLoaded(function () {
            var container = document.getElementById(options.containerId || 'ocp-location-map');
            if (!container) return;
            var map = new maplibregl.Map({
                container: container,
                style: styleUrl(),
                center: [options.lon || -110.95, options.lat || 29.07],
                zoom: options.zoom || 12,
                attributionControl: false
            });
            map.addControl(new maplibregl.NavigationControl({ showCompass: true }), 'top-right');
            map.addControl(new maplibregl.AttributionControl({
                compact: true,
                customAttribution: 'MapLibre GL JS'
            }), 'bottom-right');
            map.on('error', function (event) {
                if (event && event.error) notifyError(event.error.message || 'Map error');
            });
            map.on('load', onStyleLoaded);
            map.on('style.load', onStyleLoaded);
            map.on('click', function (event) {
                if (!state.data.picking) return;
                if (state.dotNet) {
                    try { state.dotNet.invokeMethodAsync('OnMapClick', event.lngLat.lat, event.lngLat.lng); } catch (e) { }
                }
            });
            state.map = map;
            if (state.dotNet) {
                try { state.dotNet.invokeMethodAsync('OnMapReady'); } catch (e) { }
            }
            state.observer = new MutationObserver(function () {
                var theme = currentTheme();
                if (theme === state.theme) return;
                state.theme = theme;
                if (state.map) { state.ready = false; state.map.setStyle(styleUrl()); }
            });
            state.observer.observe(document.body, { attributes: true, attributeFilter: ['class'] });
        });
    };

    window.ocpLocationUpdate = function (payload) {
        state.data = payload || state.data;
        state.loadErrorSent = false;
        if (!state.map) return;
        updateSources(!!state.data.fit);
    };

    window.ocpLocationDispose = function () {
        if (state.observer) { try { state.observer.disconnect(); } catch (e) { } state.observer = null; }
        if (state.map) { try { state.map.remove(); } catch (e) { } state.map = null; }
        state.dotNet = null;
        state.ready = false;
        state.pendingFit = true;
    };
})();
