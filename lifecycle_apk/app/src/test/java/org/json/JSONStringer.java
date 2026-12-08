package org.json;

import java.io.StringWriter;

/**
 * JVM-test compatibility for Android's JSONStringer return descriptors.
 *
 * Production bytecode is compiled against android.jar, where every fluent
 * method returns JSONStringer. JSON-java exposes the same methods on JSONWriter
 * with JSONWriter returns. A desktop-only compilation hides that ABI mismatch.
 *
 * Keep JSON-java's real writer, escaping, numbers, nesting validation and
 * exceptions. Only the covariant return descriptors are adapted. This class is
 * in the test source set and is never packaged into the Android application.
 */
public class JSONStringer extends JSONWriter {
    public JSONStringer() {
        super(new StringWriter());
    }

    @Override public JSONStringer object() throws JSONException {
        super.object();
        return this;
    }

    @Override public JSONStringer endObject() throws JSONException {
        super.endObject();
        return this;
    }

    @Override public JSONStringer array() throws JSONException {
        super.array();
        return this;
    }

    @Override public JSONStringer endArray() throws JSONException {
        super.endArray();
        return this;
    }

    @Override public JSONStringer key(String name) throws JSONException {
        super.key(name);
        return this;
    }

    @Override public JSONStringer value(Object value) throws JSONException {
        super.value(value);
        return this;
    }

    @Override public JSONStringer value(boolean value) throws JSONException {
        super.value(value);
        return this;
    }

    @Override public JSONStringer value(double value) throws JSONException {
        super.value(value);
        return this;
    }

    @Override public JSONStringer value(long value) throws JSONException {
        super.value(value);
        return this;
    }

    @Override public String toString() {
        return mode == 'd' ? writer.toString() : null;
    }
}
