"use strict";

tp.Ready(function () {
    const button = new tp.Button("#About");
    button.On(tp.Events.Click, function () {
        tp.InfoBox("Mini CRM · TripousJS " + tp.Version);
    });
    button.Enabled = true;
});
