/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Carries the name, resolved title and provider data for one visible FactBox. */
public class JsonItemFactBox {
    private String name;
    private String title;
    private Object data;

    //  ● Construction
    /** Creates an empty JsonItemFactBox for population or JSON input. */
    public JsonItemFactBox() {
    }

    //  ● Properties
    /** Returns the declared FactBox name. */
    public String name() {
        return name;
    }
    /** Sets the declared FactBox name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the resolved display title. */
    public String title() {
        return title;
    }
    /** Sets the resolved display title. */
    public void setTitle(String value) {
        title = value;
    }
    /** Returns the value supplied by the provider. */
    public Object data() {
        return data;
    }
    /** Sets the value supplied by the provider. */
    public void setData(Object value) {
        data = value;
    }
}
