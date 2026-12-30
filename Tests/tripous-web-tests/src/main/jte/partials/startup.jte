@import tripous.StartupInfo
@param StartupInfo model
@param String contextPath
@param String caption = "Startup"

<section><img src="${contextPath}/images/toolbar/find.png" alt="">${caption} <strong>${model.step().name()}</strong></section>
