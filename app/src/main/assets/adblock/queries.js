(function() {
  'use strict';

  // Queries page for SB.pages
  SB.pages.queries = {
    show: function() {
      // Build filter options once
      SB.queriesBuildFilters();

      // Load queries initially
      SB.queriesLoad();

      // Set up auto-refresh
      if (document.getElementById('autoRefresh')) {
        if (document.getElementById('autoRefresh').checked) {
          SB.queriesInterval = setInterval(SB.queriesLoad, 5000);
        }
        document.getElementById('autoRefresh').onchange = function() {
          if (this.checked) {
            SB.queriesInterval = setInterval(SB.queriesLoad, 5000);
          } else {
            clearInterval(SB.queriesInterval);
            SB.queriesInterval = null;
          }
        };
      }
    },
    hide: function() {
      if (SB.queriesInterval) {
        clearInterval(SB.queriesInterval);
        SB.queriesInterval = null;
      }
    }
  };

  // Build filter selects
  SB.queriesBuildFilters = function() {
    // Status select
    var statusSelect = document.getElementById('queryStatusFilter');
    if (statusSelect) {
      var statuses = ['', 'GRAVITY', 'GRAVITY_CNAME', 'DENYLIST', 'REGEX', 'FORWARDED', 'CACHE', 'ALLOWLIST', 'LOCAL', 'SPECIAL', 'FAILED'];
      var labels = ['', 'All', 'Blocked (CNAME)', 'Blocked (deny list)', 'Blocked (regex)', 'Forwarded', 'From cache', 'Allowed (allow list)', 'Local record', 'Answered locally', 'Failed'];
      statusSelect.innerHTML = '';
      statuses.forEach(function(s, i) {
        var opt = document.createElement('option');
        opt.value = s;
        opt.textContent = labels[i] || 'All';
        statusSelect.appendChild(opt);
      });
    }

    // Type select
    var typeSelect = document.getElementById('queryTypeFilter');
    if (typeSelect) {
      var types = ['', 'A', 'AAAA', 'HTTPS', 'PTR', 'SRV', 'TXT', 'OTHER'];
      types.forEach(function(t) {
        var opt = document.createElement('option');
        opt.value = t;
        opt.textContent = t || 'All';
        typeSelect.appendChild(opt);
      });
    }
  };

  // Query status plain word mapping
  SB.queriesStatusLabel = function(status) {
    var map = {
      'GRAVITY': 'Blocked (list)',
      'GRAVITY_CNAME': 'Blocked (CNAME)',
      'DENYLIST': 'Blocked (deny list)',
      'REGEX': 'Blocked (regex)',
      'FORWARDED': 'Forwarded',
      'CACHE': 'From cache',
      'ALLOWLIST': 'Allowed (allow list)',
      'LOCAL': 'Local record',
      'SPECIAL': 'Answered locally',
      'FAILED': 'Failed'
    };
    return map[status] || status;
  };

  // Load queries from API
  SB.queriesLoad = function() {
    try {
      var domainFilter = document.getElementById('queryDomainFilter') || {};
      var statusFilter = document.getElementById('queryStatusFilter');
      var typeFilter = document.getElementById('queryTypeFilter');

      var params = 'length=200';
      if (domainFilter && domainFilter.value) {
        params += '&domain=' + encodeURIComponent(domainFilter.value);
      }
      if (statusFilter && statusFilter.value) {
        params += '&status=' + statusFilter.value;
      }
      if (typeFilter && typeFilter.value) {
        params += '&type=' + typeFilter.value;
      }

      fetch('/api/queries?' + params, { credentials: 'same-origin' })
      .then(function(resp) { if (!resp.ok) throw new Error('API error: ' + resp.status); return resp.json(); })
      .then(function(data) {
        SB.queriesRender(data.queries || []);
      })
      .catch(function(e) {
        SB.error(e.message);
      });
    } catch (e) {
      SB.error(e.message);
    }
  };

  // Render queries into table
  SB.queriesRender = function(queries) {
    var tbody = document.getElementById('queriesTableBody');
    if (!tbody) return;

    tbody.innerHTML = '';

    queries.forEach(function(q) {
      var tr = document.createElement('tr');

      // Time
      var timeTd = document.createElement('td');
      timeTd.textContent = SB.time(q.time);
      tr.appendChild(timeTd);

      // Type
      var typeTd = document.createElement('td');
      typeTd.textContent = q.type || '';
      tr.appendChild(typeTd);

      // Domain
      var domainTd = document.createElement('td');
      domainTd.textContent = q.domain || '';
      tr.appendChild(domainTd);

      // Client IP
      var clientTd = document.createElement('td');
      clientTd.textContent = (q.client && q.client.ip) || '';
      tr.appendChild(clientTd);

      // Status - with plain word and class
      var statusTd = document.createElement('td');
      var statusClass = 'blocked';
      var statusLabel = SB.queriesStatusLabel(q.status);
      if (q.status === 'GRAVITY' || q.status === 'GRAVITY_CNAME' || q.status === 'DENYLIST' || q.status === 'REGEX') {
        statusTd.className = 'blocked';
      } else {
        statusTd.className = 'allowed';
        statusLabel = SB.queriesStatusLabel(q.status);
      }
      // Use SB.esc for safety when setting textContent from API
      statusTd.textContent = SB.esc(statusLabel);
      tr.appendChild(statusTd);

      // Reply
      var replyTd = document.createElement('td');
      var replyTime = '';
      if (q.reply && q.reply.time !== undefined) {
        replyTime = (q.reply.time * 1).toFixed(1);
      }
      replyTd.textContent = replyTime;
      tr.appendChild(replyTd);

      // Action button cell
      var actionTd = document.createElement('td');
      var domain = q.domain || '';
      var actBtn;

      if (q.status === 'GRAVITY' || q.status === 'GRAVITY_CNAME' || q.status === 'DENYLIST' || q.status === 'REGEX') {
        // Blocked - show Allow button
        actBtn = document.createElement('button');
        actBtn.className = 'btn-small allow-btn';
        actBtn.dataset.domain = domain;
        actBtn.dataset.act = 'allow';
        actBtn.textContent = 'Allow';
        actionTd.appendChild(actBtn);
      } else {
        // Allowed - show Deny button
        actBtn = document.createElement('button');
        actBtn.className = 'btn-small deny-btn';
        actBtn.dataset.domain = domain;
        actBtn.dataset.act = 'deny';
        actBtn.textContent = 'Deny';
        actionTd.appendChild(actBtn);
      }

      // Confirmation span next to button
      var confSpan = document.createElement('span');
      confSpan.className = 'conf-span';
      confSpan.textContent = '';
      actionTd.appendChild(confSpan);

      tr.appendChild(actionTd);

      tbody.appendChild(tr);
    });

    // Set up event delegation on tbody for action buttons
    var qTbody = document.getElementById('queriesTableBody');
    if (qTbody) {
      qTbody.onclick = function(e) {
        var btn = e.target.closest('button');
        if (!btn || !btn.classList.contains('allow-btn') && !btn.classList.contains('deny-btn')) return;

        var domain = btn.dataset.domain;
        var act = btn.dataset.act; // 'allow' or 'deny'

        if (!domain) {
          SB.error('No domain specified for action');
          return;
        }

        // Show confirmation
        var confSpan = btn.nextElementSibling;
        if (confSpan && confSpan.classList.contains('conf-span')) {
          confSpan.textContent = 'Processing...';
        }

        var postBody = JSON.stringify({ domain: domain, comment: 'From query log' });

        fetch('/api/domains/' + act + '/exact', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'X-FTL-SID': SB.sid },
          body: postBody
        })
        .then(function(resp) { if (!resp.ok) throw new Error('API error'); return resp.json(); })
        .then(function(data) {
          // Show confirmation
          if (confSpan) {
            if (act === 'allow') {
              confSpan.textContent = 'Allowed';
              confSpan.style.color = '#00a65a';
            } else {
              confSpan.textContent = 'Denied';
              confSpan.style.color = '#dd4b39';
            }
            // Clear after 3 seconds
            setTimeout(function() { confSpan.textContent = ''; confSpan.style.color = ''; }, 3000);
          }
        })
        .catch(function(e) {
          SB.error(e.message);
          if (confSpan) confSpan.textContent = 'Failed';
        });
      };
    }
  };

  // Debounced filter change handler
  SB.queriesFiltersDebounced = debounce(function() {
    SB.queriesLoad();
  }, 400);

  // Set up filter change listeners
  SB.queriesSetupFilters = function() {
    var domainInput = document.getElementById('queryDomainFilter');
    if (domainInput) {
      domainInput.addEventListener('input', SB.queriesFiltersDebounced);
    }

    var statusSelect = document.getElementById('queryStatusFilter');
    if (statusSelect) {
      statusSelect.addEventListener('change', SB.queriesFiltersDebounced);
    }

    var typeSelect = document.getElementById('queryTypeFilter');
    if (typeSelect) {
      typeSelect.addEventListener('change', SB.queriesFiltersDebounced);
    }
  };

  // Helper: debounce a function
  function debounce(fn, wait) {
    var timeoutId;
    return function() {
      clearTimeout(timeoutId);
      timeoutId = setTimeout(fn, wait);
    };
  }
})();