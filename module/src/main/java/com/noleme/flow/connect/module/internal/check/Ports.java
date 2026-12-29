package com.noleme.flow.connect.module.internal.check;


import com.noleme.flow.connect.module.type.NodeType.Port;

import java.util.List;

/** What a step takes and gives. */
public record Ports(List<Port> inputs, List<Port> outputs) {}
