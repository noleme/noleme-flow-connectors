/**
 * Flows that a file describes. Each connector declares a {@link com.noleme.flow.connect.module.FlowModule}, and a flow picks its steps among
 * theirs.
 * <pre>
 *   a text ─ definition ─▶ FlowDefinition ─ internal.check ─▶ CheckedFlow ─ internal.build ─▶ nodes, to run
 *                                                │
 *                                                ├─ internal.describe ─▶ description, for a UI
 *                                                └─ internal.code ─▶ code, to go on in Java
 * </pre>
 * To declare a module:
 * <ul>
 *   <li>{@code type}: what it offers, which is its types of steps, its connection and its wrappers</li>
 *   <li>{@code settings}: what the settings of a step or of a connection are written with</li>
 *   <li>{@code item}: values of any library, for the steps that take anything</li>
 * </ul>
 * To use the modules:
 * <ul>
 *   <li>{@code graph}: from a file to the nodes of noleme-flow. {@link com.noleme.flow.connect.module.graph.FlowTypes} is where it starts</li>
 *   <li>{@code definition}: a flow as a file holds it, and what is wrong with it</li>
 *   <li>{@code description}: what a UI is told of the modules, of a step, and of what a run is given</li>
 *   <li>{@code code}: a flow as Java</li>
 *   <li>{@code variable}: values that settings use without asking the run for them, such as {@code ${now.date}}</li>
 *   <li>{@code run}: what a run tells, and what it is told</li>
 *   <li>{@code secret}: where the secrets of the connections come from</li>
 *   <li>{@code step} and {@code slice}: the steps of the module {@code flow} that are a class, for flows that are written in Java</li>
 * </ul>
 * And {@code internal}, how it's done, which may change at any time:
 * <ul>
 *   <li>{@code check} gets steps ready, or tells why they can't be,
 *   {@code build} makes their nodes, {@code settings} reads the settings of a step, {@code step} reads a step
 *   or a wrapper from its class, {@code describe} tells a UI what there is, {@code code} writes a flow as Java, and {@code core} has the steps of the module {@code flow}</li>
 * </ul>
 */
package com.noleme.flow.connect.module;
