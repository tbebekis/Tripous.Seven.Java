@import tripous.StartupInfo
@param StartupInfo info
@param String message
@param String contextPath

<!doctype html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Tripous MVC test</title>
    <link rel="stylesheet" href="${contextPath}/_content/TripousJS/css/tp-Variables.css">
    <link rel="stylesheet" href="${contextPath}/_content/TripousJS/css/tp.css">
    <link rel="stylesheet" href="${contextPath}/_content/TripousJS/css/tp-UI.css">
    <script src="${contextPath}/_content/TripousJS/js/tp.js"></script>
    <script src="${contextPath}/_content/TripousJS/js/tp-Data.js"></script>
    <script src="${contextPath}/_content/TripousJS/js/tp-UI.js"></script>
    <script src="${contextPath}/_content/TripousJS/js/tp-Grid.js"></script>
    <script src="${contextPath}/_content/TripousJS/js/tp-WebDesk.js"></script>
</head>
<body>
    <main>
        <h1>${message}</h1>
        <p>Startup step: <strong>${info.step().name()}</strong></p>
        <button id="About" type="button">Show TripousJS version</button>
    </main>
    <script>
        tp.Ready(function () {
            const button = new tp.Button("#About");
            button.On(tp.Events.Click, function () {
                tp.InfoBox("TripousJS " + tp.Version);
            });
        });
    </script>
</body>
</html>
