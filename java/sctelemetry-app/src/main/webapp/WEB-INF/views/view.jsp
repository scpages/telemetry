<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!doctype html>
<html lang="en"><head>
<meta charset="utf-8">
<meta name="viewport" content="width=1000">
<title><c:out value="${title}"/> · SCTelemetry Web</title>
<link rel="icon" href="${pageContext.request.contextPath}/favicon.ico">
<link rel="preconnect" href="https://fonts.googleapis.com">
<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Orbitron:wght@500;700&family=Rajdhani:wght@500;600;700&display=swap" rel="stylesheet">
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/style.css">
</head><body>
<c:choose>
  <c:when test="${user != null}">
    <div class="app">
      <aside class="side">
        <div class="brand">SC<b>TELEMETRY</b></div>
        <div class="tag"><c:out value="${appTagline}"/></div>
        <nav>
          <a href="${pageContext.request.contextPath}/sources" class="${active == 'sources' ? 'active' : ''}">Sources</a>
          <a href="${pageContext.request.contextPath}/groups"  class="${active == 'groups'  ? 'active' : ''}">Groups</a>
          <a href="${pageContext.request.contextPath}/api"     class="${active == 'api'     ? 'active' : ''}">API docs</a>
          <a href="${pageContext.request.contextPath}/about"   class="${active == 'about'   ? 'active' : ''}">About</a>
          <a href="${pageContext.request.contextPath}/logout">Log out</a>
        </nav>
        <div class="foot">BUILD v<c:out value="${appVersion}"/></div>
      </aside>
      <div class="content"><main>${body}</main></div>
    </div>
  </c:when>
  <c:otherwise>
    <div class="center">
      <div class="brand">SC<b>TELEMETRY</b></div>
      <div class="tag"><c:out value="${appTagline}"/></div>
      ${body}
    </div>
  </c:otherwise>
</c:choose>
</body></html>
