// core.js - SimBridge ad blocking client

(function() {
  'use strict';

  // ---------- Helpers ----------

  SB = window.SB = {};

  SB.esc = function(s) {
    if (s === null || s === undefined) return '';
    String(s);
    return String(s).replace(/[&<>"']/g, function(m) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#x27;' }[m];
    });
  };

  SB.num = function(n) {
    return Number(n).toLocaleString();
  };

  SB.time = function(unixSeconds) {
    return new Date(unixSeconds * 1000).toLocaleString();
  };

  SB.bytes = function(n) {
    if (n < 1024) return n + ' B';
    if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB';
    if (n < 1024 * 1024 * 1024) return (n / (1024 * 1024)).toFixed(1) + ' MB';
    return (n / (1024 * 1024 * 1024)).toFixed(1) + ' GB';
  };

  // ---------- API ----------

  SB.sid = (function() {
    try {
      return sessionStorage.getItem('SB_sid');
    } catch (e) {
      return null;
    }
  })();

  SB.setSid = function(sid) {
    try {
      sessionStorage.setItem('SB_sid', sid);
    } catch (e) {}
  };

  SB.api = async function(method, path, body) {
    const headers = {};
    if (SB.sid) headers['X-FTL-SID'] = SB.sid;
    const opts = {
      method: method,
      headers: headers,
      credentials: 'same-origin'
    };
    if (body !== undefined && body !== null) {
      opts.body = JSON.stringify(body);
      opts.headers['Content-Type'] = 'application/json';
    }
    const url = path;
    const resp = await fetch(url, opts);
    if (resp.status === 401) {
      SB.showLogin();
      throw new Error('401 Unauthorized');
    }
    const text = await resp.text();
    const data = text ? JSON.parse(text) : {};
    if (resp.ok) return data;
    const err = data.error && data.error.message ? data.error.message : resp.statusText;
    throw new Error(err);
  };

  SB.error = function(msg) {
    let banner = document.getElementById('SB_error_banner');
    if (!banner) {
      banner = document.createElement('div');
      banner.id = 'SB_error_banner';
      banner.style.cssText = 'position:fixed;top:0;left:0;width:100%;background:#ff5f57;color:#fff;padding:10px 15px;z-index:9999;font-family:system-ui;';
      banner.innerHTML = ' <span style="vertical-align:middle"></span><span id="SB_error_text" style="vertical-align:middle; margin-left:15px;"></span><button id="SB_error_close" style="position:absolute;right:15px;background:none;border:none;color:#fff;font-weight:bold;cursor:pointer;">×</button>';
      document.body.insertBefore(banner, document.body.firstChild);
      document.getElementById('SB_error_close').onclick = function() {
        banner.remove();
      };
      banner.onclick = function(e) {
        if (e.target === banner) banner.remove();
      };
    }
    document.getElementById('SB_error_text').textContent = msg;
    banner.style.display = 'block';
    // auto-remove after 8 seconds
    setTimeout(function() { banner.style.display = 'none'; }, 8000);
  };

  // ---------- Pages ----------

  SB.pages = {};

  SB.go = function(name) {
    // hide all sections whose id ends with "Section"
    var sections = document.querySelectorAll('[id$="Section"]');
    sections.forEach(function(s) { s.style.display = 'none'; });

    // mark sidebar link active
    var links = document.querySelectorAll('#sidebar a');
    links.forEach(function(l) { l.classList.remove('active'); });
    var activeLink = document.querySelector('#sidebar a[data-route="' + name + '"]');
    if (activeLink) activeLink.classList.add('active');

    // hide previous page
    var prev = SB.pages[name + '_prev'];
    if (prev && typeof prev.hide === 'function') try { prev.hide(); } catch (e) {}

    // show new page
    var page = SB.pages[name];
    if (page) {
      try {
        if (typeof page.show === 'function') page.show();
      } catch (e) {
        SB.error(e.message || 'Page show error');
      }
    }

    // store previous
    SB.pages[name + '_prev'] = page;
  };

  SB.showLogin = function() {
    document.getElementById('loginScreen').style.display = 'block';
    document.getElementById('mainLayout').style.display = 'none';
  };

  SB.showApp = function() {
    document.getElementById('loginScreen').style.display = 'none';
    document.getElementById('mainLayout').style.display = 'block';
  };

  // ---------- DOMContentLoaded ----------

  document.addEventListener('DOMContentLoaded', function() {
    // 1. Parse sid from search
    var search = location.search;
    var sid = null;
    if (search) {
      var params = new URLSearchParams(search);
      sid = params.get('sid');
      if (sid) {
        SB.setSid(sid);
        // remove sid from URL
        history.replaceState(null, '', location.pathname + location.hash);
      }
    }

    // 2. Login form
    var loginBtn = document.getElementById('loginBtn');
    var passwordInput = document.getElementById('password');
    var loginScreen = document.getElementById('loginScreen');
    var mainLayout = document.getElementById('mainLayout');

    function doLogin() {
      var pwd = passwordInput.value;
      fetch('/api/auth', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ password: pwd }),
        credentials: 'same-origin'
      })
      .then(function(resp) {
        if (!resp.ok) throw new Error('Wrong password');
        return resp.json();
      })
      .then(function(data) {
        if (data.session && data.session.valid) {
          SB.setSid(data.session.sid);
          SB.showApp();
          SB.go(location.hash.slice(1) || 'dashboard');
        } else {
          SB.error('Wrong password');
        }
      })
      .catch(function(err) {
        SB.error(err.message || 'Login failed');
      });
    }

    if (loginBtn) loginBtn.onclick = doLogin;

    if (passwordInput) {
      passwordInput.onkeypress = function(e) {
        if (e.key === 'Enter') doLogin();
      };
    }

    // 3. Routing / sidebar
    function buildSidebar() {
      var sidebar = document.getElementById('sidebar');
      if (!sidebar) return;
      var nav = sidebar.querySelector('nav');
      if (!nav) return;
      var links = nav.querySelectorAll('a');
      var routes = ['dashboard','queries','lists','domains','clients','localdns','settings','tools'];
      if (links.length === 0) {
        routes.forEach(function(r) {
          var a = document.createElement('a');
          a.href = '#' + r;
          a.textContent = r.charAt(0).toUpperCase() + r.slice(1);
          a.setAttribute('data-route', r);
          nav.appendChild(a);
        });
      }
    }

    buildSidebar();

    // hashchange routing
    window.onhashchange = function() {
      SB.go(location.hash.slice(1) || 'dashboard');
    };

    // initial route
    SB.go(location.hash.slice(1) || 'dashboard');

    // 4. Status line
    var statusLine = document.getElementById('statusLine');
    var refreshStatus = function() {
      if (!SB.sid) return;
      Promise.all([
        fetch('/api/dns/blocking', { credentials: 'same-origin' }),
        fetch('/api/info/system', { credentials: 'same-origin' })
      ]).then(function(resps) {
        var blockingResp = resps[0];
        var systemResp = resps[1];
        var blockingData = blockingResp.ok ? blockingResp.json() : null;
        var systemData = systemResp.ok ? systemResp.json() : null;

        if (blockingData && systemData) {
          var state = systemData.system.state;
          var blocking = blockingData.blocking;
          var timer = blockingData.timer;

          var dotClass = 'dot-off';
          var dotText = 'Blocking off';
          var pauseOptions = '';
          var resumeBtn = '';

          if (blocking === 'enabled') {
            dotClass = 'dot-active';
            dotText = 'Blocking active';
            if (timer !== null) {
              dotText = 'Blocking paused (' + timer + ' s left)';
            }
          } else if (blocking === 'disabled') {
            dotClass = 'dot-paused';
            dotText = 'Blocking paused';
          }

          statusLine.innerHTML = '<span style="vertical-align:middle"><span class="' + dotClass + '" style="width:8px;height:8px;margin-right:4px;border-radius:50%;display:inline-block;"></span>' + dotText + '</span>';

          // build pause/resume UI
          var html = '';
          if (timer !== null) {
            html += '<select id="pauseSelect" style="margin-left:10px;">';
            html += '<option value="10">10 s</option>';
            html += '<option value="30">30 s</option>';
            html += '<option value="300">5 min</option>';
            html += '<option value="null">Until I resume</option>';
            html += '</select>';
          } else {
            html += '<button id="resumeBtn" style="margin-left:10px;">Resume</button>';
          }
          statusLine.innerHTML += '<span style="margin-left:20px;">' + html + '</span>';

          if (timer !== null) {
            document.getElementById('pauseSelect').onchange = function() {
              var sel = this.value;
              var secs = sel === 'null' ? null : parseInt(sel);
              fetch('/api/dns/blocking', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json', 'X-FTL-SID': SB.sid },
                body: JSON.stringify({ blocking: false, timer: secs })
              }).catch(function(err) { SB.error(err.message); });
            };
            document.getElementById('resumeBtn').style.display = 'none';
          } else if (document.getElementById('resumeBtn')) {
            document.getElementById('resumeBtn').style.display = 'inline-block';
            document.getElementById('resumeBtn').onclick = function() {
              fetch('/api/dns/blocking', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json', 'X-FTL-SID': SB.sid },
                body: JSON.stringify({ blocking: true })
              }).catch(function(err) { SB.error(err.message); });
            };
          }
        }
      }).catch(function(err) {
        // silent ignore
      });
    };

    if (statusLine) {
      refreshStatus();
      setInterval(refreshStatus, 10000);
    }

    // 5. If sid exists, try auth check
    if (SB.sid) {
      fetch('/api/dns/blocking', { credentials: 'same-origin' })
      .then(function(resp) {
        if (resp.status === 401) {
          SB.showLogin();
        } else if (resp.ok) {
          SB.showApp();
          SB.go(location.hash.slice(1) || 'dashboard');
        }
      })
      .catch(function() {
        SB.showLogin();
      });
    }
  });
})();