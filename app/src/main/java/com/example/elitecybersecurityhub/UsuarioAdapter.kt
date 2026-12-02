package com.example.elitecybersecurityhub

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

class UsuarioAdapter(
    private var listaUsuarios: List<Usuario>,
    private val onUsuarioClick: (Usuario) -> Unit
) : RecyclerView.Adapter<UsuarioAdapter.UsuarioViewHolder>() {

    class UsuarioViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvNombreCompleto: TextView = view.findViewById(R.id.tvNombreCompleto)
        val tvCorreoItem: TextView = view.findViewById(R.id.tvCorreoItem)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): UsuarioViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.activity_itemusuario, parent, false)
        return UsuarioViewHolder(view)
    }

    override fun onBindViewHolder(holder: UsuarioViewHolder, position: Int) {
        val usuario = listaUsuarios[position]

        holder.tvNombreCompleto.text = "${usuario.nombre} ${usuario.apellido}"
        holder.tvCorreoItem.text = usuario.email

        val estado = when (usuario.sincronizado) {
            0 -> "Pendiente de sincronizar"
            2 -> "Pendiente de actualizar"
            -1 -> "Pendiente de eliminar"
            else -> null
        }
        if (estado != null) holder.tvCorreoItem.text = "${usuario.email} · $estado"
        val contexto = holder.itemView.context
        holder.tvNombreCompleto.setTextColor(ContextCompat.getColor(contexto,
            if (estado == null) R.color.login_texto else R.color.login_error))
        holder.tvCorreoItem.setTextColor(ContextCompat.getColor(contexto,
            if (estado == null) R.color.login_texto_secundario else R.color.login_error))

        holder.itemView.setOnClickListener {
            onUsuarioClick(usuario)
        }
    }

    override fun getItemCount(): Int = listaUsuarios.size

    fun actualizarLista(nuevaLista: List<Usuario>) {
        listaUsuarios = nuevaLista
        notifyDataSetChanged()
    }
}