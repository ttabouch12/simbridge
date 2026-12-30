(function() {
  'use strict';

  // Dashboard page for SB.pages
  SB.pages.dashboard = {
    show: function() {
      // Load data now and every 10 seconds
      SB.dashboardRefresh();
      SB.dashboardInterval = setInterval(SB.dashboardRefresh, 10000);
    },
    hide: function() {
      if (SB.dashboardInterval) {
        clearInterval(SB.dashboardInterval);
        SB.dashboardInterval = null;
      }
    }
  };

  // Debounce helper
  function debounce(fn, wait) {
    var timeoutId;
    return function() {
      clearTimeout(timeoutId);
      timeoutId = setTimeout(fn, wait);
    };
  }

  // Fill four stat boxes - uses SB.num and SB.esc
  function fillStats(stats) {
    var total = SB.num(stats.queries.total);
    var blocked = SB.num(stats.queries.blocked);
    var percent = (stats.queries.percent_blocked * 100).toFixed(1) + '%';
    var domains = SB.num(stats.gravity.domains_being_blocked);

    var labels = ['Total queries', 'Queries blocked', 'Percentage blocked', 'Domains on lists'];
    var classes = ['stat-box blue', 'stat-box red', 'stat-box orange', 'stat-box green'];
    var values = [total, blocked, percent, domains];

    // Remove existing stat boxes and rebuild
    var grid = document.getElementById('statsGrid');
    grid.innerHTML = '';
    for (var i = 0; i < 4; i++) {
      var box = document.createElement('div');
      box.className = classes[i];
      // Use SB.esc for innerHTML safety
      box.innerHTML = '<div class="stat-label">' + SB.esc(labels[i]) + '</div>' +
                      '<div class="stat-value" id="stat-' + i + '">' + values[i] + '</div>';
      grid.appendChild(box);
    }
  }

  // Render a table into a card
  function renderTableCard(containerId, title, url, params) {
    var card = document.getElementById(containerId);
    if (!card) {
      card = document.createElement('div');
      card.className = 'chart-card';
      card.innerHTML = '<h3>' + title + '</h3>';
      document.getElementById('chartsGrid').appendChild(card);
      card.querySelector('h3').insertAdjacentHTML('afterend', '<table><tbody></tbody></table>');
    }
    var tbody = card.querySelector('tbody');
    if (!tbody) return;

    fetch(url + (params ? '?' + params : ''), { credentials: 'same-origin' })
    .then(function(resp) { if (!resp.ok) throw new Error('API error'); return resp.json(); })
    .then(function(data) {
      tbody.innerHTML = '';
      var items = data;
      if (title.includes('Top permitted') || title.includes('Top blocked')) {
        items = data.domains || [];
      } else if (title.includes('Top clients')) {
        items = data.clients || [];
      } else if (title.includes('Upstream')) {
        items = data.upstreams || [];
      }

      items.forEach(function(item) {
        var tr = document.createElement('tr');
        if (title.includes('Top permitted') || title.includes('Top blocked')) {
          tr.innerHTML = '<td>' + SB.esc(item.domain || '') + '</td><td>' + SB.esc(item.count || 0) + '</td>';
        } else if (title.includes('Top clients')) {
          tr.innerHTML = '<td>' + SB.esc(item.ip || '') + '</td><td>' + SB.esc(item.name || '') + '</td><td>' + SB.esc(item.count || 0) + '</td>';
        } else if (title.includes('Upstream')) {
          var avgMs = (item.statistics && item.statistics.response !== undefined)
            ? (item.statistics.response * 1000).toFixed(0) : 'N/A';
          tr.innerHTML = '<td>' + SB.esc(item.name || '') + '</td><td>' + SB.esc(item.ip || '') + '</td><td>' + SB.esc(item.count || 0) + '</td><td>' + SB.esc(avgMs) + ' ms</td>';
        }
        tbody.appendChild(tr);
      });
    })
    .catch(function(e) { SB.error(e.message); tbody.innerHTML = '<tr><td colspan="4" style="color:#888">Error loading</td></tr>'; });
  }

  // Fill charts grid: history bar chart + type doughnut + table cards
  function fillCharts(hist, summary) {
    // --- Bar chart: Queries over last 24 hours ---
    var historyCanvas = document.getElementById('historyChart');
    if (!historyCanvas) {
      var historyCard = document.createElement('div');
      historyCard.className = 'chart-card';
      historyCard.innerHTML = '<h3>Queries over last 24 hours</h3><canvas id="historyChart" width="900" height="220"></canvas>';
      document.getElementById('chartsGrid').appendChild(historyCard);
    }
    var ctx = historyCanvas.getContext('2d');
    var buckets = hist.history || [];

    // Destroy any previous chart instance
    if (window.histChartDestroy) histChartDestroy();

    if (buckets.length === 0) {
      ctx.clearRect(0, 0, 900, 220);
    } else {
      var maxTotal = 1;
      buckets.forEach(function(b) { if (b.total && b.total > maxTotal) maxTotal = b.total; });
      var barWidth = 900 / buckets.length - 2;
      var xPadding = 2;

      ctx.clearRect(0, 0, 900, 220);

      buckets.forEach(function(b, i) {
        var x = i * (barWidth + xPadding) + xPadding;
        var totalRatio = (b.total || 0) / maxTotal;
        var blockedRatio = (b.blocked || 0) / Math.max((b.total || 1), 1);

        var totalHeightPx = 220 * totalRatio;
        var blockedHeightPx = 220 * blockedRatio;

        // Green part: total - blocked (from bottom up to the blocked start)
        ctx.fillStyle = '#00a65a';
        ctx.fillRect(x, 220 - totalHeightPx, barWidth, totalHeightPx - blockedHeightPx);

        // Red part: blocked (on top)
        ctx.fillStyle = '#dd4b39';
        ctx.fillRect(x, 220 - blockedHeightPx, barWidth, blockedHeightPx);
      });

      // X-axis labels every 12 buckets
      ctx.fillStyle = '#000';
      ctx.font = '11px system-ui';
      ctx.textAlign = 'center';
      for (var i = 0; i < buckets.length; i++) {
        if (i % 12 === 0) {
          var ts = buckets[i].timestamp || 0;
          var d = new Date(ts * 1000);
          var hh = d.getHours().toString().padStart(2, '0');
          var mm = d.getMinutes().toString().padStart(2, '0');
          var label = hh + ':' + mm;
          var x = i * (barWidth + xPadding) + xPadding + barWidth / 2;
          ctx.fillText(label, x, 215);
        }
      }

      // Tooltip
      var tooltip = document.getElementById('dashboardTooltip');
      if (!tooltip) {
        tooltip = document.createElement('div');
        tooltip.id = 'dashboardTooltip';
        tooltip.style.position = 'absolute';
        tooltip.style.background = 'rgba(0,0,0,0.7)';
        tooltip.style.color = '#fff';
        tooltip.style.padding = '5px 8px';
        tooltip.style.borderRadius = '3px';
        tooltip.style.pointerEvents = 'none';
        tooltip.style.fontSize = '11px';
        tooltip.style.display = 'none';
        tooltip.style.zIndex = '1000';
        document.body.appendChild(tooltip);
      }

      canvas.addEventListener('mousemove', function(e) {
        var rect = canvas.getBoundingClientRect();
        var x = e.clientX - rect.left;
        var idx = Math.floor(x / (barWidth + xPadding));
        if (idx >= 0 && idx < buckets.length) {
          var b = buckets[idx];
          var ts = b.timestamp || 0;
          var d = new Date(ts * 1000);
          var hh = d.getHours().toString().padStart(2, '0');
          var mm = d.getMinutes().toString().padStart(2, '0');
          var time = hh + ':' + mm;
          var total = b.total || 0;
          var blocked = b.blocked || 0;
          tooltip.style.left = (e.clientX + 10) + 'px';
          tooltip.style.top = (e.clientY - 10) + 'px';
          tooltip.style.display = 'block';
          tooltip.innerHTML = 'Time: ' + time + '<br>Total: ' + total + '<br>Blocked: ' + blocked;
        } else {
          tooltip.style.display = 'none';
        }
      });

      canvas.addEventListener('mouseleave', function() {
        tooltip.style.display = 'none';
      });
    }

    // --- Doughnut chart of query types from summary ---
    var types = summary ? summary.types : {};
    var typeCanvas = document.getElementById('typeChart');
    if (!typeCanvas) {
      var typeCard = document.createElement('div');
      typeCard.className = 'chart-card';
      typeCard.innerHTML = '<h3>Query types</h3><canvas id="typeChart" width="260" height="260"></canvas>' +
                           '<ul id="typeLegend" style="list-style:none;padding:0;margin:5px 0;font-size:12px;"></ul>';
      document.getElementById('chartsGrid').appendChild(typeCard);
    }
    ctx = typeCanvas.getContext('2d');

    if (window.typeChartDestroy) typeChartDestroy();

    var colors = ['#3c8dbc','#00a65a','#f39c12','#dd4b39','#605ca8','#d81b60','#39cccc','#777'];
    var typeLabels = Object.keys(types);
    var typeData = typeLabels.map(function(k) { return types[k]; });

    var totalSum = typeData.reduce(function(a, b) { return a + b; }, 0);
    var centerX = 130;
    var centerY = 130;
    var radius = 115;
    var startAngle = -Math.PI / 2;

    ctx.clearRect(0, 0, 260, 260);

    var currentAngle = startAngle;
    for (var i = 0; i < typeLabels.length; i++) {
      var value = typeData[i];
      var percent = totalSum > 0 ? (value / totalSum * 100).toFixed(1) : 0;
      var endAngle = currentAngle + 2 * Math.PI * (value / totalSum);

      ctx.fillStyle = colors[i] || '#777';
      ctx.beginPath();
      ctx.moveTo(centerX, centerY);
      ctx.arc(centerX, centerY, radius, currentAngle, endAngle);
      ctx.lineTo(centerX, centerY);
      ctx.fill();

      // Label inside
      var midAngle = (currentAngle + endAngle) / 2;
      var labelX = centerX + (radius - 20) * Math.cos(midAngle);
      var labelY = centerY + (radius - 20) * Math.sin(midAngle);
      ctx.fillStyle = '#000';
      ctx.font = 'bold 11px system-ui';
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      ctx.fillText(typeLabels[i] + ': ' + percent + '%', labelX, labelY);

      currentAngle = endAngle;
    }

    // Build legend
    var legendUl = document.getElementById('typeLegend');
    legendUl.innerHTML = '';
    for (var i = 0; i < typeLabels.length; i++) {
      var li = document.createElement('li');
      li.style.display = 'inline-block';
      li.style.marginRight = '15px';
      li.style.color = colors[i] || '#777';
      li.innerHTML = '<span style="display:inline-block;width:12px;height:12px;background:' + (colors[i] || '#777') + ';margin-right:4px;"></span>' +
                     typeLabels[i] + ': ' + typeData[i];
      legendUl.appendChild(li);
    }

    // --- Table cards ---
    // Top permitted domains
    renderTableCard('permittedDomainsCard', 'Top permitted domains',
      '/api/stats/top_domains', 'blocked=false&count=10');
    // Top blocked domains
    renderTableCard('blockedDomainsCard', 'Top blocked domains',
      '/api/stats/top_domains', 'blocked=true&count=10');
    // Top clients
    renderTableCard('topClientsCard', 'Top clients',
      '/api/stats/top_clients', 'count=10');
    // Upstream servers
    renderTableCard('upstreamsCard', 'Upstream servers',
      '/api/stats/upstreams');
  }

  // Main refresh function
  SB.dashboardRefresh = function() {
    try {
      Promise.all([
        fetch('/api/stats/summary', { credentials: 'same-origin' }),
        fetch('/api/history', { credentials: 'same-origin' })
      ]).then(function(resps) {
        var statsResp = resps[0];
        var historyResp = resps[1];
        if (!statsResp.ok || !historyResp.ok) {
          throw new Error('API error: ' + (statsResp.status + historyResp.status));
        }
        return Promise.all([
          statsResp.json(),
          historyResp.json()
        ]);
      }).then(function(results) {
        fillStats(results[0]);
        fillCharts(results[1], results[0].summary || {});
      }).catch(function(e) {
        SB.error(e.message);
      });
    } catch (e) {
      SB.error(e.message);
    }
  };
})();