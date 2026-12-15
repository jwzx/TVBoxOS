(function () {
    'use strict';
    var state, source, lines, pending, editing, busy = false, tab = 'saved';
    function el(id) { return document.getElementById(id); }
    function visible(id, value) { el(id).hidden = !value; }
    function text(id, value) { el(id).textContent = value; }
    function click(id, fn) { el(id).onclick = fn; }
    function status(message, error) {
        text('status', message || '');
        el('status').className = error ? 'error' : '';
    }
    function lock(value) {
        busy = value;
        var controls = document.querySelectorAll('button,input');
        for (var i = 0; i < controls.length; i++) controls[i].disabled = value;
    }
    function connected(value) {
        visible('pair', !value);
        visible('manager', value);
        visible('refresh', value);
        visible('disconnect', value);
        visible('retry', false);
        if (!value) {
            state = source = editing = lines = pending = null;
            text('list', '');
            el('code').value = '';
            tab = 'saved';
            clearApk();
        }
    }
    function request(fields, success) {
        if (busy) return;
        lock(true);
        status(fields.op === 'preview' ? '正在从电视读取线路…' : '正在连接电视…');
        TVRemote.send('/manage', fields, function (error, data, code) {
            lock(false);
            if (code === 403) connected(false);
            if (error) { status(error, true); return; }
            status('');
            success(data);
        });
    }
    function node(parent, kind, value, style) {
        var item = document.createElement(kind);
        if (style) item.className = style;
        if (value) item.textContent = value;
        parent.appendChild(item);
        return item;
    }
    function button(parent, label, action, style) {
        var item = node(parent, 'button', label, style);
        item.type = 'button';
        item.onclick = action;
    }
    function reset() {
        source = lines = pending = editing = null;
        visible('confirm', false);
        visible('editor', false);
        visible('list', true);
    }
    function load(data) {
        state = data;
        reset();
        connected(true);
        render();
    }
    function refresh() { request({op:'state'}, load); }
    function change(fields, message) {
        request(fields, function (data) { load(data); status(message); });
    }
    function confirmAction(title, detail, action) {
        visible('defaults', false);
        pending = action;
        text('confirmTitle', title);
        text('confirmText', detail);
        visible('list', false);
        visible('confirm', true);
        visible('add', false);
        visible('editor', false);
        el('no').focus();
    }
    function edit(entry) {
        visible('defaults', false);
        reset();
        editing = entry;
        status('');
        text('heading', entry ? '编辑多仓' : '添加多仓');
        visible('add', false);
        visible('list', false);
        visible('editor', true);
        el('name').value = entry ? entry.name : '';
        el('url').value = entry ? entry.url : '';
        el('name').focus();
    }
    function collection(entry) {
        var card = node(el('list'), 'article', '', 'card');
        if (state.source === entry.url) node(card, 'div', '当前多仓', 'tag');
        node(card, 'h2', entry.name || '未命名多仓');
        node(card, 'span', entry.url, 'url');
        var actions = node(card, 'div', '', 'actions');
        button(actions, '选择线路', function () {
            request({op:'preview', source:entry.url}, function (data) {
                source = entry;
                lines = data.lines;
                render();
                if (data.origin) status(data.origin + ' · 共 ' + lines.length + ' 条线路');
                el('back').focus();
            });
        }, 'primary');
        button(actions, '编辑', function () { edit(entry); });
        button(actions, '移除', function () {
            confirmAction('移除这个多仓？', (entry.name || entry.url) + '。当前配置和线路历史会保留。', function () {
                change({op:'remove', source:entry.url}, '已移除多仓');
            });
        }, 'danger');
    }
    function copy(url) {
        var input = node(document.body, 'textarea');
        input.value = url;
        input.style.position = 'fixed';
        input.style.top = '0';
        input.style.left = '-9999px';
        input.select();
        input.setSelectionRange(0, url.length);
        var ok = false;
        try { ok = document.execCommand('copy'); } catch (ignore) {}
        document.body.removeChild(input);
        if (ok) status('地址已复制');
        else window.prompt('请长按复制线路地址', url);
    }
    function line(entry) {
        var history = tab === 'history';
        var current = state.url === entry.url && (history || state.source === source.url);
        var card = node(el('list'), 'article', '', 'card');
        if (current) node(card, 'div', '当前使用', 'tag');
        node(card, 'h2', entry.name || '未命名线路');
        node(card, 'span', entry.url, 'url');
        if (history) {
            if (entry.source) node(card, 'p', '所属多仓 · ' + entry.source, 'url');
            node(card, 'time', new Date(entry.usedAt).toLocaleString());
        }
        var actions = node(card, 'div', '', 'actions');
        if (!current) button(actions, '切换', function () {
            change({op:history ? 'history' : 'activate', source:history ? '' : source.url, url:entry.url},
                '已设置当前线路，电视将重新加载');
        }, 'primary');
        button(actions, '复制地址', function () { copy(entry.url); });
        if (history) button(actions, '删除', function () {
            confirmAction('删除这条历史记录？', entry.name || entry.url, function () {
                change({op:'forget', url:entry.url}, '已删除历史记录');
            });
        }, 'danger');
    }
    function render() {
        var history = tab === 'history';
        var owner = '';
        state.collections.forEach(function (item) {
            if (item.url === state.source) owner = item.name;
        });
        text('owner', owner ? '当前线路 · ' + owner : '当前线路');
        text('current', state.name || (state.url ? '点播配置' : '尚未配置'));
        text('address', state.url);
        visible('restore', !!state.previous);
        text('restore', '回退上一条');
        visible('apkPanel', tab === 'apk');
        visible('linePanel', tab !== 'apk');
        el('apkTab').setAttribute('aria-pressed', String(tab === 'apk'));
        el('saved').setAttribute('aria-pressed', String(tab === 'saved'));
        el('historyTab').setAttribute('aria-pressed', String(history));
        visible('add', !source && !history);
        visible('defaults', tab === 'saved' && !source);
        visible('back', !!source);
        text('heading', history ? '线路历史' : source ? (source.name || '线路选择') : '我的多仓');
        text('list', '');
        var entries = history ? state.history : source ? lines : state.collections;
        if (!entries.length) node(el('list'), 'p', history ? '暂无线路历史' : '添加多仓地址后即可选择线路。', 'card');
        entries.forEach(history || source ? line : collection);
    }
    function showTab(next) {
        tab = next;
        reset();
        status('');
        render();
    }
    click('saved', function () { showTab('saved'); });
    click('defaults', function () {
        change({op:'defaults'}, '默认多仓已就绪，已有配置和当前线路已保留');
    });
    click('historyTab', function () { showTab('history'); });
    var apkId = '';
    function clearApk() {
        apkId = '';
        el('apkFile').value = el('apkUrl').value = '';
        visible('apkRetry', false);
        visible('apkProgress', false);
        text('apkInfo', '');
        text('apkDetail', '');
    }
    function mb(bytes) { return (bytes / 1048576).toFixed(2) + ' MB'; }
    function showApk(data) {
        apkId = data.id;
        text('apkInfo', data.name + ' · ' + data.version + ' · ' + mb(data.size) + '\n' + data.packageName);
        visible('apkRetry', true);
    }
    function apkDone(error, code) {
        lock(false);
        visible('apkProgress', false);
        text('apkDetail', '');
        if (code === 403) connected(false);
        if (error && apkId && code !== 403) {
            visible('apkRetry', true);
            text('apkDetail', '可重试上次成功推送的安装包');
        }
        status(error || '已发起安装，请在电视上确认。若提示授权，请按系统指引操作。', !!error);
    }
    function install() {
        lock(true);
        status('正在打开电视安装界面…');
        TVRemote.send('/apk/install', {id:apkId}, function (error, data, code) { apkDone(error, code); });
    }
    function transfer(local) {
        var file = el('apkFile').files[0], url = el('apkUrl').value.trim();
        if (local && (!file || !/\.apk$/i.test(file.name) || !file.size || file.size > 314572800))
            return status('请选择不超过 300 MB 的 APK 文件', true);
        if (!local && !/^https:\/\//i.test(url)) return status('请输入公网 HTTPS 下载直链', true);
        var active = true;
        function progress(event) {
            if (!active) return;
            var bar = el('apkProgress'), size = event.total, count = event.loaded || 0;
            if (size > 0) bar.value = Math.floor(count * 100 / size);
            else bar.removeAttribute('value');
            text('apkDetail', size > 0 && count === size ? '电视正在解析安装包…' :
                (local ? '已上传 ' : '电视已下载 ') + mb(count) + (size > 0 ? ' / ' + mb(size) + ' · ' + bar.value + '%' : ''));
        }
        function poll() {
            if (!active) return;
            TVRemote.send('/apk/status', {}, function (error, data) {
                if (!active || error) return;
                progress({loaded:data.received, total:data.total});
                setTimeout(poll, 800);
            });
        }
        lock(true);
        status('');
        visible('apkInfo', false);
        visible('apkRetry', false);
        visible('apkProgress', true);
        progress({total:local ? file.size : 0});
        if (!local) setTimeout(poll, 800);
        TVRemote.send(local ? '/apk/upload' : '/apk/download', local ? {file:file} : {url:url},
            function (error, data, code) {
                active = false;
                visible('apkInfo', true);
                if (error) { apkDone(error, code); return; }
                showApk(data);
                install();
            }, progress);
    }
    click('apkTab', function () {
        showTab('apk');
        lock(true);
        TVRemote.send('/apk/status', {}, function (error, data, code) {
            lock(false);
            if (code === 403) connected(false);
            if (error) status(error, true);
            else if (data.apk) showApk(data.apk);
            else {
                apkId = '';
                text('apkInfo', '');
                text('apkDetail', '');
                visible('apkRetry', false);
            }
        });
    });
    click('apkUpload', function () { transfer(true); });
    click('apkDownload', function () { transfer(false); });
    click('apkRetry', install);
    click('back', function () { showTab('saved'); });
    click('cancel', function () { showTab('saved'); });
    click('no', function () { showTab(tab); });
    click('yes', function () { if (pending) pending(); });
    click('add', function () { edit(null); });
    click('restore', function () {
        confirmAction('恢复上一条线路？', state.previous, function () {
            change({op:'restore'}, '已恢复上一条配置');
        });
    });
    click('refresh', refresh);
    click('retry', refresh);
    click('disconnect', function () {
        request({op:'disconnect'}, function () { connected(false); status('已断开配对'); });
    });
    el('editor').onsubmit = function (event) {
        event.preventDefault();
        change({op:'save', source:editing ? editing.url : '', name:el('name').value.trim(), url:el('url').value.trim()},
            '已保存，选择线路后才会切换');
    };
    el('pair').onsubmit = function (event) {
        event.preventDefault();
        request({op:'pair', code:el('code').value.trim()}, refresh);
    };
    status('正在连接电视…');
    TVRemote.start(function (error, data, code) {
        if (code === 403) connected(false);
        else if (error) visible('retry', true);
        else if (data.session) { refresh(); return; }
        else load(data);
        status(error, !!error);
    });
}());
