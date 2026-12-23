// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

(function () {
    function saved() {
        try { if (localStorage.getItem('ocp-theme') === 'light') return 'light'; } catch (e) { }
        return /(?:^|;\s*)ocp\.theme=light(?:;|$)/.test(document.cookie) ? 'light' : 'dark';
    }
    function remember(theme) {
        try { localStorage.setItem('ocp-theme', theme); } catch (e) { }
        document.cookie = 'ocp.theme=' + theme + '; path=/; max-age=31536000; samesite=lax';
    }
    function apply(theme) {
        if (!document.body.classList.contains('t-' + theme)) {
            document.body.classList.remove('t-dark', 't-light');
            document.body.classList.add('t-' + theme);
        }
        document.documentElement.style.colorScheme = theme;
        var meta = document.querySelector('meta[name="theme-color"]');
        var color = theme === 'light' ? '#f3efe3' : '#16201c';
        if (meta) meta.setAttribute('content', color);
    }
    var initial = saved();
    remember(initial);
    apply(initial);
    // Page changes inside the dashboard patch the body class back to what the server sent.
    // Put the parent's choice back after every one of them, and whenever the class is reset.
    function reapply() { apply(saved()); }
    if (window.Blazor && window.Blazor.addEventListener) {
        window.Blazor.addEventListener('enhancedload', reapply);
    } else {
        document.addEventListener('DOMContentLoaded', function () {
            if (window.Blazor && window.Blazor.addEventListener) window.Blazor.addEventListener('enhancedload', reapply);
        });
    }
    new MutationObserver(reapply).observe(document.body, { attributes: true, attributeFilter: ['class'] });
    window.ocpSetLanguageCookie = function (lang) {
        document.cookie = 'ocp.lang=' + encodeURIComponent(lang) + '; path=/; max-age=31536000; samesite=lax';
    };
    window.ocpToggleTheme = function () {
        var next = document.body.classList.contains('t-light') ? 'dark' : 'light';
        remember(next);
        apply(next);
    };
    window.ocpAntiforgeryToken = function () {
        var input = document.querySelector('#af-form input[name="__RequestVerificationToken"], input[name="__RequestVerificationToken"]');
        return input ? input.value : null;
    };
    window.ocpReadTextarea = function (el) {
        return el && typeof el.value === 'string' ? el.value : '';
    };
    window.ocpJsonPost = async function (url, body) {
        var token = window.ocpAntiforgeryToken();
        var response = await fetch(url, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', 'RequestVerificationToken': token || '' },
            body: body ? JSON.stringify(body) : null
        });
        if (!response.ok) {
            var text = await response.text();
            var message = text;
            var data = null;
            try { data = JSON.parse(text); if (data && typeof data.error === 'string') message = data.error; } catch (e) { data = null; }
            var error = new Error(message || ('HTTP ' + response.status));
            error.data = data;
            throw error;
        }
        return response.json();
    };
    window.ocpSaveDeviceNotice = async function (deviceId, screenNotice, cameraNotice, hasCameraLightOrShutter) {
        await window.ocpJsonPost('/api/devices/' + deviceId + '/notices', {
            screenNotice: screenNotice,
            cameraNotice: cameraNotice,
            hasCameraLightOrShutter: hasCameraLightOrShutter
        });
        return true;
    };

    window.ocpRequestUpdate = async function (button, deviceId) {
        var original = button.textContent;
        button.disabled = true;
        button.textContent = (window.ocpStrings && window.ocpStrings.requesting) || 'Requesting…';
        try {
            await window.ocpJsonPost('/api/devices/' + deviceId + '/update');
            button.textContent = (window.ocpStrings && window.ocpStrings.updateRequested) || 'Update requested';
        } catch (e) {
            button.textContent = original;
            button.disabled = false;
            alert(((window.ocpStrings && window.ocpStrings.updateFailed) || 'Could not request the update: ') + e.message);
        }
    };

    var lunaWelcomeReturnFocus = null;
    window.ocpLunaWelcomeOpen = function () {
        var dialog = document.querySelector('.luna-welcome');
        if (!dialog) return;
        lunaWelcomeReturnFocus = document.activeElement;
        if (typeof dialog.focus === 'function') dialog.focus();
    };
    window.ocpLunaWelcomeHide = function () {
        var backdrop = document.querySelector('.luna-welcome-backdrop');
        if (!backdrop) return Promise.resolve();
        return new Promise(function (resolve) {
            var finished = false;
            var finish = function () {
                if (finished) return;
                finished = true;
                backdrop.removeEventListener('animationend', onEnd);
                resolve();
            };
            var onEnd = function (event) {
                if (event.target === backdrop) finish();
            };
            backdrop.addEventListener('animationend', onEnd);
            backdrop.classList.add('lw-closing');
            setTimeout(finish, 180);
        });
    };
    window.ocpLunaWelcomeClose = function () {
        if (lunaWelcomeReturnFocus && typeof lunaWelcomeReturnFocus.focus === 'function') {
            lunaWelcomeReturnFocus.focus();
        }
        lunaWelcomeReturnFocus = null;
    };
})();

// Job 19j: keep the visited-sites scroll position across the 30 s quiet refresh.
window.ocpVisitsScrollTop = function () {
    var el = document.querySelector('.visits-scroll');
    return el ? el.scrollTop : 0;
};
window.ocpVisitsScrollSet = function (value) {
    var el = document.querySelector('.visits-scroll');
    if (el) el.scrollTop = value;
};

// Job 21b: keep the parent message thread at the newest message, but never yank
// a parent who scrolled up; show a small jump button instead.
(function () {
    var state = {};
    function thread(id) { return document.getElementById(id); }
    function pill(id) { return document.getElementById(id); }
    function atBottom(el) {
        return !el || el.scrollHeight - el.scrollTop - el.clientHeight <= 24;
    }
    window.ocpMessages = {
        afterRender: function (threadId, pillId, token) {
            var el = thread(threadId);
            if (!el) return;
            var st = state[threadId] || (state[threadId] = { token: null, bottom: true });
            var button = pill(pillId);
            var first = st.token === null;
            var changed = st.token !== token;
            var wasBottom = st.bottom;
            st.token = token;
            st.bottom = atBottom(el);
            if (first || (changed && wasBottom)) {
                el.scrollTop = el.scrollHeight;
                st.bottom = true;
                if (button) button.hidden = true;
            } else if (changed && !wasBottom && button) {
                button.hidden = false;
            }
            if (!el.dataset.ocpScrollBound) {
                el.dataset.ocpScrollBound = '1';
                el.addEventListener('scroll', function () {
                    st.bottom = atBottom(el);
                    if (st.bottom && button) button.hidden = true;
                }, { passive: true });
            }
        },
        scrollToBottom: function (threadId, pillId) {
            var el = thread(threadId);
            if (el) el.scrollTop = el.scrollHeight;
            var button = pill(pillId);
            if (button) button.hidden = true;
            var st = state[threadId];
            if (st) st.bottom = true;
        },
        scrollToDay: function (dayId) {
            var el = document.getElementById(dayId);
            if (el) el.scrollIntoView({ block: 'start' });
        }
    };
})();

// Header clock
(function () {
    function tick() {
        var text = new Date().toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
        document.querySelectorAll('[data-fm-clock]').forEach(function (el) { if (el.textContent !== text) el.textContent = text; });
    }
    tick();
    setInterval(tick, 15000);
    document.addEventListener('DOMContentLoaded', tick);
})();

// Job 41: dashboard quick chat panel bridge, drafts and focus return.
(function () {
    var state = { ref: null, key: null, openHandler: null, visibilityHandler: null, focusReturn: null };

    function rememberFocus() {
        if (state.focusReturn) return;
        var active = document.activeElement;
        state.focusReturn = active && active !== document.body ? active : null;
    }

    window.ocpQuickChatOpen = function (childId) {
        document.dispatchEvent(new CustomEvent('ocp-quickchat-open', { detail: { childId: childId || null } }));
    };

    window.ocpQuickChatRememberFocus = rememberFocus;

    window.ocpQuickChatRestoreFocus = function () {
        var target = state.focusReturn;
        state.focusReturn = null;
        if (target && typeof target.focus === 'function' && document.contains(target)) target.focus();
    };

    window.ocpQuickChatIsVisible = function () {
        return document.visibilityState !== 'hidden';
    };

    window.ocpQuickChatGetLastChild = function (familyId) {
        try { return localStorage.getItem('ocp-quickchat-last-' + familyId) || ''; } catch (e) { return ''; }
    };

    window.ocpQuickChatSetLastChild = function (familyId, childId) {
        try { localStorage.setItem('ocp-quickchat-last-' + familyId, childId || ''); } catch (e) { }
    };

    window.ocpQuickChatSubscribe = function (dotNetRef, key) {
        window.ocpQuickChatUnsubscribe();
        state.ref = dotNetRef;
        state.key = key;
        state.openHandler = function (event) {
            rememberFocus();
            var childId = event && event.detail ? event.detail.childId : null;
            try { dotNetRef.invokeMethodAsync('OpenForChild', childId); } catch (e) { }
        };
        state.visibilityHandler = function () {
            try { dotNetRef.invokeMethodAsync('OnVisibilityChanged', document.visibilityState !== 'hidden'); } catch (e) { }
        };
        document.addEventListener('ocp-quickchat-open', state.openHandler);
        document.addEventListener('visibilitychange', state.visibilityHandler);
    };

    window.ocpQuickChatUnsubscribe = function (key) {
        if (!state.key) return;
        if (key !== undefined && key !== null && key !== state.key) return;
        if (state.openHandler) document.removeEventListener('ocp-quickchat-open', state.openHandler);
        if (state.visibilityHandler) document.removeEventListener('visibilitychange', state.visibilityHandler);
        state.ref = null;
        state.key = null;
        state.openHandler = null;
        state.visibilityHandler = null;
    };

    window.ocpDraftGet = function (key) {
        try { return sessionStorage.getItem('ocp-draft-' + key) || ''; } catch (e) { return ''; }
    };
    window.ocpDraftSet = function (key, value) {
        try { sessionStorage.setItem('ocp-draft-' + key, value || ''); } catch (e) { }
    };
    window.ocpDraftClear = function (key) {
        try { sessionStorage.removeItem('ocp-draft-' + key); } catch (e) { }
    };
})();

// Job 46: keep the active main tab visible when the tab bar scrolls sideways on phones.
(function () {
    function revealActiveTab() {
        var active = document.querySelector('.fm-tabs .fm-tab.active');
        if (active && typeof active.scrollIntoView === 'function') {
            try { active.scrollIntoView({ block: 'nearest', inline: 'center' }); } catch (e) { }
        }
    }
    document.addEventListener('DOMContentLoaded', revealActiveTab);
    window.addEventListener('load', revealActiveTab);
    if (window.Blazor && window.Blazor.addEventListener) {
        window.Blazor.addEventListener('enhancedload', revealActiveTab);
    }
})();

// Job 46: Home remembers which device (or all) the parent picked.
window.ocpHomeGetSelection = function (familyId) {
    try { return localStorage.getItem('ocp-home-device-' + familyId) || ''; } catch (e) { return ''; }
};
window.ocpHomeSetSelection = function (familyId, value) {
    try { localStorage.setItem('ocp-home-device-' + familyId, value || ''); } catch (e) { }
};

// Job 47: open the right Permissions card for old /websites and /apps links,
// and reach a category anchor such as /websites#category-ai.
window.ocpScrollToId = function (id) {
    if (!id) return;
    var el = document.getElementById(id);
    if (el && typeof el.scrollIntoView === 'function') {
        try { el.scrollIntoView({ block: 'start' }); } catch (e) { }
    }
};
