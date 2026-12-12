// Copyright (c) 2026 Qualcomm Technologies, Inc. and/or its subsidiaries.
// SPDX-License-Identifier: BSD-3-Clause
package com.geniex.demo

import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import io.noties.markwon.Markwon
import io.noties.markwon.ext.tables.TablePlugin

data class Message(val content: String, val type: MessageType, val evidence: String? = null, val diagnostics: String? = null, val actions: List<String> = emptyList()) {
    fun fullText(): String = content + (evidence?.let { "\n\n--- Source evidence ---\n$it" } ?: "") + (diagnostics?.let { "\n\n--- Performance ---\n$it" } ?: "")
}
enum class MessageType(val value: Int) { USER(0), ASSISTANT(1), PROFILE(2), LOADING(5) }

/** Render only the visible answer; long source text is parsed on demand. */
class ChatAdapter(private val messages: List<Message>, private val onAction: (String)->Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var renderer: Markwon? = null
    private fun markwon(context: Context): Markwon = renderer ?: Markwon.builder(context).usePlugin(TablePlugin.create(context)).build().also { renderer=it }
    override fun getItemViewType(position: Int) = messages[position].type.value
    override fun getItemCount() = messages.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater=LayoutInflater.from(parent.context)
        return when(viewType) {
            MessageType.ASSISTANT.value -> AiHolder(inflater.inflate(R.layout.item_ai_message,parent,false),markwon(parent.context),onAction)
            MessageType.LOADING.value -> LoadingHolder(inflater.inflate(R.layout.item_loading_message,parent,false))
            MessageType.USER.value -> TextHolder(inflater.inflate(R.layout.item_user_message,parent,false))
            else -> TextHolder(inflater.inflate(R.layout.item_profile_message,parent,false))
        }
    }
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val m=messages[position]
        when(holder) { is AiHolder -> holder.bind(m); is TextHolder -> holder.text.text=m.content; is LoadingHolder -> holder.text.text=m.content.ifBlank{"Consulting medical library…"} }
    }
    private class LoadingHolder(view:View):RecyclerView.ViewHolder(view) { val text:TextView=view.findViewById(R.id.tv_loading) }
    private class TextHolder(view:View):RecyclerView.ViewHolder(view) { val text:TextView=view.findViewById(R.id.tv_message) }
    private class AiHolder(view:View,private val renderer:Markwon,private val onAction:(String)->Unit):RecyclerView.ViewHolder(view) {
        private val text:TextView=view.findViewById(R.id.tv_message)
        private val sourceButton:Button=view.findViewById(R.id.btn_evidence)
        private val source:TextView=view.findViewById(R.id.tv_evidence)
        private val metricsButton:Button=view.findViewById(R.id.btn_metrics)
        private val metrics:TextView=view.findViewById(R.id.tv_metrics)
        private val actions:LinearLayout=view.findViewById(R.id.ll_source_actions)
        fun bind(message:Message) {
            renderer.setMarkdown(text, message.content)
            text.setTextIsSelectable(true)
            text.setOnLongClickListener {
                val cb=itemView.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("GenieX Medical",message.fullText()))
                Toast.makeText(itemView.context,"Response and evidence copied",Toast.LENGTH_SHORT).show();true
            }
            actions.removeAllViews()
            message.actions.take(5).forEach { command ->
                actions.addView(Button(itemView.context).apply {
                    text=command; isAllCaps=false; setOnClickListener{onAction(command)}
                })
            }
            actions.visibility=if(message.actions.isEmpty()) View.GONE else View.VISIBLE
            source.text=""; source.visibility=View.GONE
            metrics.text=""; metrics.visibility=View.GONE
            sourceButton.visibility=if(message.evidence.isNullOrBlank()) View.GONE else View.VISIBLE
            sourceButton.text="Show source evidence"
            sourceButton.setOnClickListener {
                if(source.visibility==View.VISIBLE){source.visibility=View.GONE; source.text="";sourceButton.text="Show source evidence"}
                else {renderer.setMarkdown(source,message.evidence.orEmpty());source.visibility=View.VISIBLE;sourceButton.text="Hide source evidence"}
            }
            metricsButton.visibility=if(message.diagnostics.isNullOrBlank()) View.GONE else View.VISIBLE
            metricsButton.text="Evidence review & performance"
            metricsButton.setOnClickListener {
                if(metrics.visibility==View.VISIBLE){metrics.visibility=View.GONE;metrics.text=""}
                else {metrics.text=message.diagnostics;metrics.visibility=View.VISIBLE}
            }
        }
    }
}
