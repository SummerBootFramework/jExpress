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

package test.util;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketFrame;
import io.netty.handler.codec.stomp.StompFrame;
import org.summerboot.jexpress.util.reflect.ReflectionUtil;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;


/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class ReflectionUtilTest {

    @Test
    public void testGetInboundTypeWithThreeGenericIndexes() {
        TripleInboundHandlerImpl handler = new TripleInboundHandlerImpl();

        Class<?> type0 = ReflectionUtil.getInboundType(handler, 0);
        System.out.println("type0: " + type0);
        Class<?> type1 = ReflectionUtil.getInboundType(handler, 1);
        System.out.println("type1: " + type1);
        Class<?> type2 = ReflectionUtil.getInboundType(handler, 2);
        System.out.println("type2: " + type2);

        Assert.assertEquals(type0, WebSocketFrame.class);
        Assert.assertEquals(type1, StompFrame.class);
        Assert.assertEquals(type2, TextWebSocketFrame.class);

        TripleInboundHandlerImpl2 handler2 = new TripleInboundHandlerImpl2();

        Class<?> type3 = ReflectionUtil.getInboundType(handler2, 0);
        System.out.println("type3: " + type3);
        Class<?> type4 = ReflectionUtil.getInboundType(handler2, 1);
        System.out.println("type4: " + type4);
        Class<?> type5 = ReflectionUtil.getInboundType(handler2, 2);
        System.out.println("type5: " + type5);

        Assert.assertEquals(type3, String.class);
        Assert.assertEquals(type4, List.class);
        Assert.assertEquals(type5, Map.class);

        TripleInboundHandlerImpl3 handler3 = new TripleInboundHandlerImpl3();
        Class<?> type6 = ReflectionUtil.getInboundType(handler3, 0);
        System.out.println("type6: " + type6);
        Class<?> type7 = ReflectionUtil.getInboundType(handler3, 1);
        System.out.println("type7: " + type7);
        Class<?> type8 = ReflectionUtil.getInboundType(handler3, 2);
        System.out.println("type8: " + type8);
        Assert.assertEquals(type6, null);
        Assert.assertEquals(type7, null);
        Assert.assertEquals(type8, null);
    }

    @Test
    public void testGetInboundTypeIndexOutOfRange() {
        TripleInboundHandlerImpl handler = new TripleInboundHandlerImpl();
        Assert.assertNull(ReflectionUtil.getInboundType(handler, 3));
    }

    private abstract static class TripleInboundHandler<A, B, C> extends SimpleChannelInboundHandler<A> {
    }


    private static class TripleInboundHandlerImpl extends TripleInboundHandler<WebSocketFrame, StompFrame, TextWebSocketFrame> {
        @Override
        protected void channelRead0(ChannelHandlerContext ctx, WebSocketFrame msg) {
            // no-op for unit test
        }
    }

    private interface TripleInboundHandler2<A, B, C> {
    }

    private static class TripleInboundHandlerImpl2 implements TripleInboundHandler2<String, List, Map> {

    }

    private static class TripleInboundHandlerImpl3<String, List, Map> {

    }
}