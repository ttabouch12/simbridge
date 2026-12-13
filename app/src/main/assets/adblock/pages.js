(function() {
  'use strict';

  // Keep track of whether listeners have been attached
  var listenersAttached = false;

  // =====================================================
  // LISTENERS (attached once)
  // =====================================================
  function attachListeners() {
    if (listenersAttached) return;
    listenersAttached = true;

    // --- Lists form ---
    var addListBtn = document.getElementById('addListBtn');
    if (addListBtn) {
      addListBtn.onclick = function() {
        var addr = document.getElementById('newListAddress');
        var comment = document.getElementById('newListComment');
        if (!addr || !comment) return;
        var body = {
          address: addr.value.trim(),
          comment: comment.value.trim()
        };
        SB.api('POST', '/api/lists', body)
          .then(function() {
            addr.value = '';
            comment.value = '';
            SB.pages.lists.show();
          })
          .catch(function(e) { SB.error(e.message); });
      };
    }

    // --- Domains form ---
    var addDomainBtn = document.getElementById('addDomainBtn');
    if (addDomainBtn) {
      addDomainBtn.onclick = function() {
        var domainInp = document.getElementById('newDomain');
        var typeSel = document.getElementById('newDomainType');
        var kindSel = document.getElementById('newDomainKind');
        var wildcardChk = document.getElementById('newDomainWildcard');
        var commentInp = document.getElementById('newDomainComment');
        if (!domainInp || !typeSel || !kindSel) return;
        var domain = domainInp.value.trim();
        if (!domain) return;
        var type = typeSel.value;
        var kind = kindSel.value;
        var comment = (commentInp ? commentInp.value.trim() : '') || '';
        var finalKind = kind;
        var finalDomain = domain;
        if (wildcardChk && wildcardChk.checked) {
          // escape dots, wrap with (\.|^) ... $
          var escaped = domain.replace(/\./g, '\\.');
          finalDomain = '(\\\\.|^)' + escaped + '$';
          finalKind = 'regex';
        }
        var body = { domain: finalDomain, comment: comment };
        SB.api('POST', '/api/domains/' + type + '/' + finalKind, body)
          .then(function() {
            domainInp.value = '';
            if (commentInp) commentInp.value = '';
            SB.pages.domains.show();
          })
          .catch(function(e) { SB.error(e.message); });
      };
    }

    // --- Clients form: inline name edit on blur ---
    var clientsTable = document.getElementById('clientsTableBody');
    if (clientsTable) {
      clientsTable.onblur = function(e) {
        var target = e.target;
        if (target.dataset && target.dataset.editmac) {
          var mac = target.dataset.editmac;
          var newName = target.value;
          SB.api('PUT', '/api/clients/' + encodeURIComponent(mac), { name: newName })
            .catch(function(e) { SB.error(e.message); });
        }
      };
    }
  }

  // =====================================================
  // SB.pages.lists  { show, hide }
  // =====================================================
  SB.pages.lists = {
    show: function() {
      attachListeners();
      fetch('/api/lists', { credentials: 'same-origin' })
        .then(function(resp) { return resp.json(); })
        .then(function(data) {
          var tbody = document.getElementById('listsTableBody');
          if (!tbody) return;
          var lists = data.lists || [];
          tbody.innerHTML = '';
          var addedAddresses = new Set();
          lists.forEach(function(l) {
            var enabled = l.enabled !== false;
            var row = tbody.insertRow();

            // Enabled checkbox
            var cd = row.insertCell();
            var cb = document.createElement('input');
            cb.type = 'checkbox';
            cb.checked = enabled;
            cb.dataset.id = l.id;
            cb.onchange = function() {
              SB.api('PUT', '/api/lists/' + l.id, { enabled: this.checked })
                .catch(function(e) { SB.error(e.message); });
            };
            cd.appendChild(cb);

            // Address
            var ad = row.insertCell();
            var adInp = document.createElement('input');
            adInp.type = 'text';
            adInp.value = l.address || '';
            adInp.disabled = true;
            adInp.dataset.address = l.address || '';
            ad.appendChild(adInp);

            // Comment
            var cm = row.insertCell();
            var cmInp = document.createElement('input');
            cmInp.type = 'text';
            cmInp.value = l.comment || '';
            cmInp.dataset.id = l.id;
            cmInp.onblur = function() {
              var newComment = this.value.trim();
              var oldComment = this.dataset.oldcomment || '';
              if (newComment !== oldComment) {
                SB.api('PUT', '/api/lists/' + this.dataset.id, { comment: newComment })
                  .catch(function(e) { SB.error(e.message); });
              }
            };
            cm.appendChild(cmInp);
            cmInp.dataset.oldcomment = l.comment || '';

            // Domains (number)
            var nb = row.insertCell();
            nb.textContent = SB.num(l.number || 0);

            // Status
            var st = row.insertCell();
            st.textContent = l.status || '-';

            // Last updated
            var lu = row.insertCell();
            var date = l.date_updated;
            lu.textContent = (date ? SB.time(date) : 'never');

            // Delete button
            var ac = row.insertCell();
            var delBtn = document.createElement('button');
            delBtn.textContent = 'Delete';
            delBtn.dataset.id = l.id;
            delBtn.onclick = function(e) {
              e.stopPropagation();
              if (confirm('Delete list ' + l.id + '?')) {
                SB.api('DELETE', '/api/lists/' + l.id)
                  .then(function() { SB.pages.lists.show(); })
                  .catch(function(e) { SB.error(e.message); });
              }
            };
            ac.appendChild(delBtn);

            addedAddresses.add(l.address || '');
          });

          // --- Update gravity button and log (under table) ---
          var wrapper = tbody.parentElement;
          var gravityBtn = document.getElementById('gravityUpdateBtn');
          if (!gravityBtn) {
            gravityBtn = document.createElement('button');
            gravityBtn.id = 'gravityUpdateBtn';
            gravityBtn.textContent = 'Update gravity';
            gravityBtn.onclick = function() {
              SB.api('POST', '/api/action/gravity')
                .then(function() {
                  // poll every 2 s
                  var poll = setInterval(function() {
                    fetch('/api/action/gravity', { credentials: 'same-origin' })
                      .then(function(resp) { return resp.json(); })
                      .then(function(data) {
                        var pre = document.getElementById('gravityLog');
                        if (data.running === false) {
                          clearInterval(poll);
                          SB.pages.lists.show(); // reload table
                        } else {
                          var lines = (data.log || []).join('\n');
                          pre.textContent = lines;
                        }
                      })
                      .catch(function(e) { SB.error(e.message); });
                  }, 2000);
                })
                .catch(function(e) { SB.error(e.message); });
            };
            wrapper.parentElement.appendChild(gravityBtn);
          }

          var pre = document.getElementById('gravityLog');
          if (!pre) {
            pre = document.createElement('pre');
            pre.id = 'gravityLog';
            wrapper.parentElement.appendChild(pre);
          }
        })
        .catch(function(e) { SB.error(e.message); });
    },
    hide: function() {
      var tbody = document.getElementById('listsTableBody');
      if (tbody) tbody.innerHTML = '';
    }
  };

  // =====================================================
  // SB.pages.domains  { show, hide }
  // =====================================================
  SB.pages.domains = {
    show: function() {
      attachListeners();
      fetch('/api/domains', { credentials: 'same-origin' })
        .then(function(resp) { return resp.json(); })
        .then(function(data) {
          var tbody = document.getElementById('domainsTableBody');
          if (!tbody) return;
          var domains = data.domains || [];
          tbody.innerHTML = '';

          // --- tabs ---
          var tabsDiv = document.getElementById('domainFilterTabs');
          if (tabsDiv) {
            // remove existing buttons to avoid duplicates
            var existing = tabsDiv.querySelectorAll('button');
            existing.forEach(function(b) { tabsDiv.removeChild(b); });
            // add three tab buttons
            ['all', 'allow', 'deny'].forEach(function(filter) {
              var btn = document.createElement('button');
              btn.textContent = filter.charAt(0).toUpperCase() + filter.slice(1);
              if (filter === 'all') btn.classList.add('tab-active');
              btn.dataset.filter = filter;
              btn.onclick = function() {
                // remove active from all, add to clicked
                existing.forEach(function(b) { b.classList.remove('tab-active'); });
                this.classList.add('tab-active');
                SB.pages.domains.render(domains, filter, tbody);
              };
              tabsDiv.appendChild(btn);
            });
          }

          // render initial (all)
          SB.pages.domains.render(domains, 'all', tbody);
        })
        .catch(function(e) { SB.error(e.message); });
    },
    render: function(domains, filter, tbody) {
      tbody.innerHTML = '';
      domains.forEach(function(d) {
        // apply filter
        if (filter !== 'all') {
          var type = d.type; // 'allow' or 'deny'
          if ((filter === 'allow' && type !== 'allow') ||
              (filter === 'deny' && type !== 'deny')) return;
        }
        var row = tbody.insertRow();

        // Badge type
        var bt = row.insertCell();
        var badgeType = document.createElement('span');
        badgeType.className = 'badge';
        if (d.type === 'allow') {
          badgeType.style.background = 'green';
          badgeType.textContent = 'allow';
        } else {
          badgeType.style.background = 'red';
          badgeType.textContent = 'deny';
        }
        bt.appendChild(badgeType);

        // Badge kind
        var bk = row.insertCell();
        bk.textContent = d.kind || '-';

        // Domain
        var bd = row.insertCell();
        var domainInp = document.createElement('input');
        domainInp.type = 'text';
        domainInp.value = d.domain || '';
        domainInp.disabled = true;
        domainInp.dataset.domain = d.domain || '';
        bd.appendChild(domainInp);

        // Comment
        var bc = row.insertCell();
        var commentInp = document.createElement('input');
        commentInp.type = 'text';
        commentInp.value = d.comment || '';
        commentInp.dataset.id = d.id;
        commentInp.dataset.type = d.type;
        commentInp.dataset.kind = d.kind;
        commentInp.onblur = function() {
          var newComment = this.value.trim();
          var id = this.dataset.id;
          var type = this.dataset.type;
          var kind = this.dataset.kind;
          if (id && type && kind) {
            SB.api('PUT', '/api/domains/' + type + '/' + kind + '/' + encodeURIComponent(d.domain), { comment: newComment })
              .catch(function(e) { SB.error(e.message); });
          }
        };
        bc.appendChild(commentInp);

        // Enabled checkbox
        var be = row.insertCell();
        var enabled = d.enabled !== false;
        var cb = document.createElement('input');
        cb.type = 'checkbox';
        cb.checked = enabled;
        cb.dataset.type = d.type;
        cb.dataset.kind = d.kind;
        cb.dataset.domain = encodeURIComponent(d.domain || '');
        cb.onchange = function() {
          var type = this.dataset.type;
          var kind = this.dataset.kind;
          var domain = this.dataset.domain;
          SB.api('PUT', '/api/domains/' + type + '/' + kind + '/' + domain, { enabled: this.checked })
            .catch(function(e) { SB.error(e.message); });
        };
        be.appendChild(cb);

        // Date added
        var bd2 = row.insertCell();
        bd2.textContent = SB.time(d.date_added);

        // Delete button
        var ba = row.insertCell();
        var delBtn = document.createElement('button');
        delBtn.textContent = 'Delete';
        delBtn.dataset.type = d.type;
        delBtn.dataset.kind = d.kind;
        delBtn.dataset.domain = encodeURIComponent(d.domain || '');
        delBtn.onclick = function(e) {
          e.stopPropagation();
          if (confirm('Delete domain rule?')) {
            var type = this.dataset.type;
            var kind = this.dataset.kind;
            var domain = this.dataset.domain;
            SB.api('DELETE', '/api/domains/' + type + '/' + kind + '/' + domain)
              .then(function() { SB.pages.domains.show(); })
              .catch(function(e) { SB.error(e.message); });
          }
        };
        ba.appendChild(delBtn);
      });
    },
    hide: function() {
      var tbody = document.getElementById('domainsTableBody');
      if (tbody) tbody.innerHTML = '';
    }
  };

  // =====================================================
  // SB.pages.clients  { show, hide }
  // =====================================================
  SB.pages.clients = {
    show: function() {
      attachListeners();
      fetch('/api/clients', { credentials: 'same-origin' })
        .then(function(resp) { return resp.json(); })
        .then(function(data) {
          var tbody = document.getElementById('clientsTableBody');
          if (!tbody) return;
          var clients = data.clients || [];
          tbody.innerHTML = '';

          clients.forEach(function(c) {
            var row = tbody.insertRow();

            // Online dot
            var onlineTd = row.insertCell();
            var dot = document.createElement('span');
            dot.style.width = '8px';
            dot.style.height = '8px';
            dot.style.borderRadius = '50%';
            dot.style.display = 'inline-block';
            dot.style.background = c.online ? '#4caf50' : '#777';
            onlineTd.appendChild(dot);

            // Name (input)
            var nameTd = row.insertCell();
            var nameInp = document.createElement('input');
            nameInp.type = 'text';
            nameInp.value = c.name || '';
            nameInp.dataset.editmac = c.mac || '';
            nameTd.appendChild(nameInp);

            // Hostname
            var hTd = row.insertCell();
            hTd.textContent = c.hostname || '-';

            // IP
            var iTd = row.insertCell();
            iTd.textContent = c.ip || '-';

            // MAC
            var mTd = row.insertCell();
            mTd.textContent = c.mac || '-';

            // First seen
            var fTd = row.insertCell();
            fTd.textContent = SB.time(c.first_seen);

            // Last seen
            var lTd = row.insertCell();
            lTd.textContent = SB.time(c.last_seen);

            // Queries
            var qTd = row.insertCell();
            qTd.textContent = c.queries || 0;
          });

          // Hotspot note
          var noteDiv = document.getElementById('hotspotNote');
          if (noteDiv) {
            noteDiv.textContent = 'Devices that use the hotspot\'s own DNS appear as one client, "hotspot", in the statistics, because Android relays their lookups. Devices that use their own DNS server are filtered too and appear with that server\'s address.';
          }
        })
        .catch(function(e) { SB.error(e.message); });
    },
    hide: function() {
      var tbody = document.getElementById('clientsTableBody');
      if (tbody) tbody.innerHTML = '';
    }
  };
})();