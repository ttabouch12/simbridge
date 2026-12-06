(function() {
  'use strict';

  SB.pages.localdns = {
    show: async function() {
      try {
        const hosts = (await SB.api('GET', '/api/config/dns/hosts')).hosts || [];
        const cname = (await SB.api('GET', '/api/config/dns/cnameRecords')).cnameRecords || [];
        let html = '';
        hosts.forEach(function(h) {
          html += '<tr><td>' + SB.esc(h.ip) + '</td><td>' + SB.esc(h.domain) + '</td><td><button class="delBtn" data-ip="' + SB.esc(h.ip) + '" data-domain="' + SB.esc(h.domain) + '">Delete</button></td></tr>';
        });
        document.getElementById('hostsTableBody').innerHTML = html;
        html = '';
        cname.forEach(function(c) {
          html += '<tr><td>' + SB.esc(c.domain) + '</td><td>' + SB.esc(c.target) + '</td><td><button class="delBtn" data-domain="' + SB.esc(c.domain) + '" data-target="' + SB.esc(c.target) + '">Delete</button></td></tr>';
        });
        document.getElementById('cnameTableBody').innerHTML = html;
        if (!SB.localdnsDelAttached) {
          document.querySelectorAll('#hostsTableBody .delBtn, #cnameTableBody .delBtn').forEach(function(b) {
            b.onclick = function() {
              const ip = this.getAttribute('data-ip');
              const domain = this.getAttribute('data-domain');
              const target = this.getAttribute('data-target');
              if (ip) SB.api('DELETE', '/api/config/dns/hosts', { ip: ip, domain: domain }).catch(SB.error);
              else if (target) SB.api('DELETE', '/api/config/dns/cnameRecords', { domain: domain, target: target }).catch(SB.error);
            };
          });
          SB.localdnsDelAttached = true;
        }
        if (!SB.localdnsAddAttached) {
          document.getElementById('addHostBtn').onclick = function() {
            const ip = document.getElementById('newHostIp').value.trim();
            const domain = document.getElementById('newHostDomain').value.trim();
            if (ip && domain) SB.api('POST', '/api/config/dns/hosts', { ip: ip, domain: domain }).catch(SB.error);
            SB.pages.localdns.show();
          };
          SB.localdnsAddAttached = true;
        }
        if (!SB.localdnsCnameAttached) {
          document.getElementById('addCnameBtn').onclick = function() {
            const domain = document.getElementById('newCnameDomain').value.trim();
            const target = document.getElementById('newCnameTarget').value.trim();
            if (domain && target) SB.api('POST', '/api/config/dns/cnameRecords', { domain: domain, target: target }).catch(SB.error);
            SB.pages.localdns.show();
          };
          SB.localdnsCnameAttached = true;
        }
      } catch (e) { SB.error(e.message); }
    },
    hide: function() {}
  };

  SB.pages.settings = {
    show: async function() {
      try {
        const config = (await SB.api('GET', '/api/config')).config || {};
        const dns = config.dns || {};
        const upstreams = (await SB.api('GET', '/api/config/upstreams/presets')).presets || [];
        let html = '<h3>Upstream DNS servers</h3>';
        upstreams.forEach(function(p) {
          const s = p.servers.join(', ');
          const checked = dns.upstreams && dns.upstreams.some(function(s2) { return p.servers.includes(s2); });
          html += '<label><input type="checkbox" name="preset-' + p.name + '" ' + (checked ? 'checked' : '') + '>' + p.name + ' (' + s + ')</label><br>';
        });
        const custom = dns.upstreams && dns.upstreams.filter(function(s) { return !upstreams.some(function(p) { return p.servers.includes(s); }); }).join(',');
        html += '<label>Custom servers (comma separated):</label><input type="text" id="customServers" value="' + SB.esc(custom || '') + '" disabled><br><br>';
        const bm = dns.blockingMode || 'NULL';
        html += '<h3>Blocking mode</h3><select id="blockingMode"><option value="NULL" ' + (bm === 'NULL' ? 'selected' : '') + '>NULL</option><option value="NXDOMAIN" ' + (bm === 'NXDOMAIN' ? 'selected' : '') + '>NXDOMAIN</option><option value="NODATA" ' + (bm === 'NODATA' ? 'selected' : '') + '>NODATA</option><option value="IP_NODATA_AAAA" ' + (bm === 'IP_NODATA_AAAA' ? 'selected' : '') + '>IP_NODATA_AAAA</option></select>';
        html += '<div id="blockingExplanation" style="margin-top:4px;font-size:0.9em;color:#555;"></div>';
        function updEx() {
          const v = document.getElementById('blockingMode').value;
          const ex = { NULL: 'Blocked sites get the address 0.0.0.0 (recommended)', NXDOMAIN: 'Blocked sites are reported as not existing', NODATA: 'Blocked sites get an empty answer', IP_NODATA_AAAA: 'Blocked sites get the SIM phone\'s address (IPv4) and an empty IPv6 answer' }[v] || '';
          document.getElementById('blockingExplanation').textContent = ex;
        }
        updEx();
        document.getElementById('blockingMode').onchange = updEx;
        html += '<label>Blocked answer TTL (seconds):</label><input type="number" id="blockedTtl" value="' + (dns.blockedTtl || 2) + '" min="0"><br>';
        html += '<label>Cache size:</label><input type="number" id="cacheSize" value="' + (dns.cacheSize || 10000) + '" min="0"><br>';
        html += '<label>Keep the query log (days):</label><input type="number" id="retentionDays" value="' + (dns.retentionDays || 7) + '" min="0"><br><br>';
        html += '<label><input type="checkbox" id="bogusPriv" ' + (dns.bogusPriv ? 'checked' : '') + '> bogusPriv</label><br>';
        html += '<label><input type="checkbox" id="domainNeeded" ' + (dns.domainNeeded ? 'checked' : '') + '> domainNeeded</label><br>';
        html += '<label><input type="checkbox" id="cnameDeepInspect" ' + (dns.cnameDeepInspect ? 'checked' : '') + '> cnameDeepInspect</label><br>';
        html += '<label><input type="checkbox" id="queryLogging" ' + (dns.queryLogging ? 'checked' : '') + '> queryLogging</label><br><br>';
        html += '<h3>Privacy level</h3><select id="privacyLevel"><option value="0" ' + (dns.privacyLevel === 0 ? 'selected' : '') + '>0: Show everything</option><option value="1" ' + (dns.privacyLevel === 1 ? 'selected' : '') + '>1: Hide domains</option><option value="2" ' + (dns.privacyLevel === 2 ? 'selected' : '') + '>2: Hide domains and clients</option><option value="3" ' + (dns.privacyLevel === 3 ? 'selected' : '') + '>3: Anonymous mode (no log, no statistics)</option></select><br><br>';
        html += '<button id="saveConfigBtn">Save configuration</button><span id="saveStatus" style="margin-left:8px;color:green;"></span>';
        document.getElementById('configGrid').innerHTML = html;
        // custom servers logic
        function updCustom() {
          const checks = document.querySelectorAll('#configGrid input[name^="preset-"]:checked');
          const sel = [];
          checks.forEach(function(c) { const p = upstreams.find(function(x) { return x.name === c.name.replace('preset-', '') }); if (p) sel.push(...p.servers); });
          const all = upstreams.length > 0 && document.querySelectorAll('#configGrid input[name^="preset-"]:checked').length === upstreams.length;
          const ci = document.getElementById('customServers');
          ci.disabled = all;
          if (!all && ci.value === '') ci.value = '';
        }
        updCustom();
        document.querySelectorAll('#configGrid input[name^="preset-"]').forEach(function(c) { c.onchange = updCustom; });
        // save
        document.getElementById('saveConfigBtn').onclick = async function() {
          try {
            const checks = document.querySelectorAll('#configGrid input[name^="preset-"]:checked');
            const sel = [];
            checks.forEach(function(c) { const p = upstreams.find(function(x) { return x.name === c.name.replace('preset-', '') }); if (p) sel.push(...p.servers); });
            const ci = document.getElementById('customServers');
            const custom = (ci.value || '').split(',').map(function(s) { return s.trim(); }).filter(function(s) { return s.length; });
            const allUp = [...new Set(sel.concat(custom))];
            const bm = document.getElementById('blockingMode').value;
            const bt = Number(document.getElementById('blockedTtl').value);
            const cs = Number(document.getElementById('cacheSize').value);
            const rd = Number(document.getElementById('retentionDays').value);
            const body = {
              config: {
                dns: { upstreams: allUp, blockingMode: bm, blockedTtl: bt, cacheSize: cs, retentionDays: rd, bogusPriv: document.getElementById('bogusPriv').checked, domainNeeded: document.getElementById('domainNeeded').checked, cnameDeepInspect: document.getElementById('cnameDeepInspect').checked, queryLogging: document.getElementById('queryLogging').checked, privacyLevel: Number(document.getElementById('privacyLevel').value) }
              }
            };
            await SB.api('PATCH', '/api/config', body);
            document.getElementById('saveStatus').textContent = 'Saved';
            SB.pages.settings.show();
          } catch (e) { SB.error(e.message); }
        };
      } catch (e) { SB.error(e.message); }
    },
    hide: function() {}
  };

  SB.pages.tools = {
    show: async function() {
      try {
        let html = '<div class="card"><h3>Search the lists</h3><input type="text" id="searchDomain" placeholder="Enter domain"><button class="btn-primary" id="searchBtn">Search</button><div id="searchResults" style="margin-top:8px;"></div></div>';
        html += '<div class="card"><h3>System</h3><div id="systemInfo" style="margin-top:8px;"></div></div>';
        html += '<div class="card"><h3>Backup and restore</h3><button class="btn-primary" id="downloadBackupBtn">Download backup</button><input type="file" id="restoreFile" style="display:none;"><button class="btn-primary" style="margin-top:8px;" id="restoreBtn">Restore</button><div id="restoreResult" style="margin-top:8px;font-size:0.9em;"></div></div>';
        html += '<div class="card"><h3>Flush logs</h3><button class="btn-primary" id="flushLogsBtn">Flush logs</button></div>';
        document.getElementById('toolsGrid').innerHTML = html;

        // Search
        document.getElementById('searchBtn').onclick = async function() {
          const d = document.getElementById('searchDomain').value.trim();
          if (!d) return;
          try {
            const r = await SB.api('GET', '/api/search/' + encodeURIComponent(d));
            const s = r.search || {};
            let out = '<strong>Blocked:</strong> ' + (s.blocked ? 'yes' : 'no');
            if (s.reason) out += '<br><strong>Reason:</strong> ' + s.reason;
            if (s.lists && s.lists.length) out += '<br><strong>Lists:</strong> ' + s.lists.map(function(l) { return l.address; }).join(', ');
            if (s.matching_rules && s.matching_rules.length) out += '<br><strong>Matching rules:</strong> ' + s.matching_rules.map(function(r) { return r.type + ' ' + r.kind + ' ' + r.domain; }).join(', ');
            document.getElementById('searchResults').innerHTML = out;
          } catch (e) { document.getElementById('searchResults').textContent = 'Error: ' + e.message; }
        };

        // System refresh
        function refreshSys() {
          fetch('/api/info/system', { credentials: 'same-origin' }).then(function(r) { return r.json(); }).then(function(d) {
            const s = d.system || {};
            const u = s.uptime || 0;
            const m = Math.floor(u / 60);
            const s2 = u % 60;
            const b = s.battery || {};
            const v = s.version || '';
            const t = s.tunnel || {};
            const html = '<strong>State:</strong> ' + (s.state || '') + '<br><strong>Message:</strong> ' + (s.message || '') + '<br><strong>Hotspot:</strong> ' + (s.hotspot ? 'yes' : 'no') + '<br><strong>Upstream interface:</strong> ' + (s.upstream_iface || '') + '<br><strong>Uptime:</strong> ' + m + ' m ' + s2 + ' s<br><strong>Memory:</strong> ' + (s.memory_mb || 0) + ' MB<br><strong>Battery:</strong> ' + (b.level !== undefined ? b.level + '%' : 'N/A') + (b.charging !== undefined ? (b.charging ? ' charging' : ' discharging') : '') + '<br><strong>Version:</strong> ' + v + '<br><strong>Tunnel:</strong> rx ' + SB.bytes(t.rx_bytes || 0) + ' tx ' + SB.bytes(t.tx_bytes || 0);
            document.getElementById('systemInfo').innerHTML = html;
          }).catch(function(e) { document.getElementById('systemInfo').textContent = 'Error: ' + e.message; });
        }
        refreshSys();
        var sysTimer = setInterval(refreshSys, 10000);

        // Download backup
        document.getElementById('downloadBackupBtn').onclick = async function() {
          try {
            const d = await SB.api('GET', '/api/teleporter', { headers: { 'X-FTL-SID': SB.sid } });
            const blob = new Blob([JSON.stringify(d, null, 2)], { type: 'application/json' });
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a'); a.href = url; a.download = 'simbridge-adblock-backup.json'; document.body.appendChild(a); a.click(); document.body.removeChild(a); URL.revokeObjectURL(url);
          } catch (e) { SB.error(e.message); }
        };

        // Restore
        document.getElementById('restoreBtn').onclick = function() {
          const f = document.getElementById('restoreFile').files[0];
          if (!f) { document.getElementById('restoreResult').textContent = 'Please select a backup file first'; return; }
          const r = new FileReader(); r.onload = function(e) { try { SB.api('POST', '/api/teleporter', JSON.parse(e.target.result)).then(function() { document.getElementById('restoreResult').textContent = 'Restore successful'; }).catch(function(e) { document.getElementById('restoreResult').textContent = 'Restore failed: ' + e.message; }); } catch (e) { document.getElementById('restoreResult').textContent = 'Invalid JSON file'; } }; r.readAsText(f);
        };

        // Flush logs
        document.getElementById('flushLogsBtn').onclick = function() {
          if (confirm('Delete the query log and statistics?')) SB.api('POST', '/api/logs/flush').then(function() { document.getElementById('flushLogsBtn').textContent = 'Flushed'; setTimeout(function() { document.getElementById('flushLogsBtn').textContent = 'Flush logs'; }, 2000); }).catch(SB.error);
        };

        this.hide = function() { if (sysTimer) clearInterval(sysTimer); };
      } catch (e) { SB.error(e.message); }
    },
    hide: function() {}
  };

})();