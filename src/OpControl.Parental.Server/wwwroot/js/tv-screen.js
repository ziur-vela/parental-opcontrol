// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
window.ocpTvTiles = {
    _ref: null,
    _dragPkg: null,
    init: function (dotNetRef) {
        this._ref = dotNetRef;
        var list = document.getElementById('tv-tiles-editor');
        if (!list) return;
        var tiles = list.querySelectorAll('[data-pkg]');
        tiles.forEach(function (tile) {
            tile.draggable = true;
            tile.ondragstart = function (e) {
                window.ocpTvTiles._dragPkg = tile.getAttribute('data-pkg');
                if (e.dataTransfer) {
                    e.dataTransfer.effectAllowed = 'move';
                    e.dataTransfer.setData('text/plain', window.ocpTvTiles._dragPkg);
                }
                tile.classList.add('dragging');
            };
            tile.ondragend = function () { tile.classList.remove('dragging'); };
            tile.ondragover = function (e) { e.preventDefault(); tile.classList.add('dragover'); };
            tile.ondragleave = function () { tile.classList.remove('dragover'); };
            tile.ondrop = function (e) {
                e.preventDefault();
                tile.classList.remove('dragover');
                var from = window.ocpTvTiles._dragPkg;
                var to = tile.getAttribute('data-pkg');
                if (from && to && from !== to && window.ocpTvTiles._ref) {
                    window.ocpTvTiles._ref.invokeMethodAsync('MoveAppBefore', from, to);
                }
                window.ocpTvTiles._dragPkg = null;
            };
        });
    }
};
