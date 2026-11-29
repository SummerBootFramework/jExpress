/*
 * Copyright 2005-2026 Du Law Office - jExpress, The Summer Boot Framework Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://apache.org
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package test.measure_donnot_guess.domainmock;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class RPCRequest {

    //@JsonAdapter(ConvertableEnum.Adapter.class)

    /**
     * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
     */
    public enum ConvertableEnum {
        MODE1("MODE1_Converted"),
        MODE2("MODE2_Converted");

        private String sbsValue;

        ConvertableEnum(String sbsValue) {
            this.sbsValue = sbsValue;
        }

        @JsonValue//Convertable
        public String getValue() {
            return sbsValue;
        }

        @Override
        public String toString() {
            return sbsValue;
        }

        @JsonCreator//Convertable
        public static ConvertableEnum fromValue(String value) {
            for (ConvertableEnum b : ConvertableEnum.values()) {
                if (b.name().equals(value)) {//Convertable
                    return b;
                }
            }
            throw new IllegalArgumentException("Unexpected value '" + value + "'");
        }

//        public static class Adapter extends TypeAdapter<ConvertableEnum> {
//
//            @Override
//            public void write(final JsonWriter jsonWriter, final ConvertableEnum enumeration) throws IOException {
//                jsonWriter.value(enumeration.getValue());
//            }
//
//            @Override
//            public ConvertableEnum read(final JsonReader jsonReader) throws IOException {
//                String value = jsonReader.nextString();
//                return ConvertableEnum.fromValue(value);
//            }
//        }
    }

    @JsonProperty("mode")
    private ConvertableEnum mode;

    @JsonProperty("clientID")
    private long clientId;

    @JsonProperty("value")
    private String value;

    public RPCRequest() {
    }

    public ConvertableEnum getMode() {
        return mode;
    }

    public void setMode(ConvertableEnum mode) {
        this.mode = mode;
    }

    public long getClientId() {
        return clientId;
    }

    public void setClientId(long clientId) {
        this.clientId = clientId;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

}
