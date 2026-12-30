@param String contextPath
@param String token

<!doctype html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>WebDesk Ajax test</title>
    <script src="${contextPath}/_content/TripousJS/js/tp.js"></script>
</head>
<body>
    <main id="Workspace" data-operations-url="${contextPath}/Ajax/Execute">
        <h1>WebDesk Ajax test</h1>
        <label>Message <input id="Message" value="Hello"></label>
        <button id="Echo" type="button">Send message</button>
        <output id="Result"></output>
        <form method="post" action="${contextPath}/logout">
            <input type="hidden" name="__RequestVerificationToken" value="${token}">
            <button type="submit">Sign out</button>
        </form>
    </main>
    <script>
        tp.Urls.AjaxExecute = document.getElementById("Workspace").dataset.operationsUrl;
        tp.AjaxOnRequestHeadersDefaultHandler = function (args) {
            args.XHR.setRequestHeader("RequestVerificationToken",
                document.querySelector("input[name=__RequestVerificationToken]").value);
        };
        document.getElementById("Echo").onclick = async function () {
            const result = await tp.AjaxRequest.Execute("Test.Echo", { Message: document.getElementById("Message").value });
            document.getElementById("Result").textContent = result.User + " · " + result.ClientType + " · " + result.Message;
        };
    </script>
</body>
</html>
