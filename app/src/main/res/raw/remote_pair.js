(function () {
    'use strict';
    var key = 'tvbox.remote.session';
    var token = '';
    try { token = sessionStorage.getItem(key) || ''; } catch (ignore) {}

    function remember(value) {
        token = value || '';
        try {
            if (token) sessionStorage.setItem(key, token);
            else sessionStorage.removeItem(key);
        } catch (ignore) {}
    }

    function send(path, fields, done, progress) {
        var apk = path.indexOf('/apk/') === 0;
        var request = new XMLHttpRequest();
        var body = [];
        if (!apk) Object.keys(fields).forEach(function (name) {
            body.push(encodeURIComponent(name) + '=' + encodeURIComponent(fields[name]));
        });
        request.open('POST', path, true);
        request.timeout = apk && progress ? 330000 : 30000;
        if (!apk) request.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded; charset=UTF-8');
        if (apk && fields.url) request.setRequestHeader('X-Apk-Url', encodeURIComponent(fields.url));
        if (apk && fields.id) request.setRequestHeader('X-Apk-Id', fields.id);
        if (apk && fields.file && request.upload) request.upload.onprogress = progress;
        request.setRequestHeader('X-TVBox-Request', '1');
        if (token) request.setRequestHeader('X-TVBox-Session', token);
        request.onload = function () {
            var data = {};
            if (path === '/manage' || apk) {
                try { data = JSON.parse(request.responseText); }
                catch (ignore) { done('电视返回异常，请检查连接后重试'); return; }
            }
            if (request.status === 403) {
                remember('');
                done(data.error || '请先进入多仓管理配对', null, 403);
            } else if (request.status !== 200 || data.error) {
                done(data.error || '操作失败，请刷新重试');
            } else {
                if (fields.op === 'pair') remember(data.session);
                if (fields.op === 'disconnect') remember('');
                done('', data);
            }
        };
        request.onerror = request.ontimeout = function () {
            done('无法连接电视，请确认在同一网络并刷新核对状态');
        };
        request.send(apk ? fields.file || null : body.join('&'));
    }

    var fragment = /^#pair=(\d{6})$/.exec(location.hash);
    if (fragment) {
        try { history.replaceState(null, '', location.pathname + location.search); }
        catch (ignore) { location.hash = ''; }
    }
    function start(done) {
        if (fragment) {
            var code = fragment[1];
            fragment = null;
            send('/manage', {op:'pair', code:code}, done);
        } else if (token) {
            send('/manage', {op:'state'}, done);
        } else done('', null, 403);
    }
    window.TVRemote = {send:send, start:start};
    var status = document.getElementById('pairStatus');
    if (status) start(function (error, data) {
        status.textContent = error || (data ? '已配对，可管理多仓和推送配置' : '搜索或推送前请先与电视配对');
    });
}());
